package io.github.future0923.debug.tools.idea.client.socket

import io.github.future0923.debug.tools.common.codec.PacketFrameDecoder
import io.github.future0923.debug.tools.common.codec.PacketNettyDecoder
import io.github.future0923.debug.tools.common.codec.PacketNettyEncoder
import io.github.future0923.debug.tools.common.protocal.packet.Packet
import io.github.future0923.debug.tools.idea.client.socket.dispatcher.ClientDispatchHandler
import io.github.future0923.debug.tools.idea.client.socket.dispatcher.ClientPacketDispatcher
import io.netty.bootstrap.Bootstrap
import io.netty.channel.Channel
import io.netty.channel.ChannelFuture
import io.netty.channel.ChannelFutureListener
import io.netty.channel.ChannelInitializer
import io.netty.channel.ChannelOption
import io.netty.channel.EventLoopGroup
import io.netty.channel.MultiThreadIoEventLoopGroup
import io.netty.channel.nio.NioIoHandler
import io.netty.channel.socket.SocketChannel
import io.netty.channel.socket.nio.NioSocketChannel
import io.netty.handler.timeout.IdleStateHandler
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * DebugTools 与 agent 通信的 Netty TCP 客户端。
 *
 * 单连接、自动重连，收到的数据包由 ClientPacketDispatcher 分发给业务处理器。
 */
class DebugToolsTcpClient(
    private val config: ClientConfig,
    private val dispatcher: ClientPacketDispatcher,
) {

    private lateinit var group: EventLoopGroup

    private lateinit var bootstrap: Bootstrap

    @Volatile
    private var channel: Channel? = null

    /**
     * 当前重连次数
     */
    private var retryCount = 0

    private val started = AtomicBoolean(false)

    private val stateListeners = CopyOnWriteArrayList<(ClientConnectState) -> Unit>()

    private val channelActiveListeners = CopyOnWriteArrayList<() -> Unit>()

    var state: ClientConnectState = ClientConnectState.UNATTACHED
        private set(value) {
            if (field == value) {
                return
            }
            field = value
            stateListeners.forEach { listener -> listener(value) }
        }

    init {
        start()
    }

    /**
     * 初始化 Netty 事件循环和协议编解码管道。
     */
    fun start() {
        if (!started.compareAndSet(false, true)) {
            return
        }
        state = ClientConnectState.UNATTACHED
        group = MultiThreadIoEventLoopGroup(
            1,
            ThreadFactory { r ->
                Thread(r).apply {
                    name = "DebugTools-Netty-Client-IO"
                    isDaemon = true
                }
            },
            NioIoHandler.newFactory(),
        )
        bootstrap = Bootstrap()
        bootstrap.group(group)
            .channel(NioSocketChannel::class.java)
            .option(ChannelOption.TCP_NODELAY, true)
            .option(ChannelOption.SO_KEEPALIVE, true)
            .handler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    val p = ch.pipeline()
                    p.addLast("idle", IdleStateHandler(12, 5, 0, TimeUnit.SECONDS))
                    p.addLast("frame", PacketFrameDecoder.newDefault())
                    p.addLast("decoder", PacketNettyDecoder())
                    p.addLast("encoder", PacketNettyEncoder())
                    p.addLast("dispatch", ClientDispatchHandler(dispatcher, ::markApplicationReady))
                }
            })
    }

    /**
     * 监听连接状态变化，便于 UI 事件驱动刷新而不是轮询。
     */
    fun addStateListener(listener: (ClientConnectState) -> Unit): AutoCloseable {
        stateListeners.add(listener)
        return AutoCloseable {
            stateListeners.remove(listener)
        }
    }

    /**
     * 监听原始 TCP 通道可写事件，用于重连后主动补领 pending 响应。
     */
    fun addChannelActiveListener(listener: () -> Unit): AutoCloseable {
        channelActiveListeners.add(listener)
        return AutoCloseable {
            channelActiveListeners.remove(listener)
        }
    }

    fun connect(onConnectSuccess: Runnable?, onConnectFailed: Runnable?) {
        if (!started.get()) {
            return
        }
        state = if (state == ClientConnectState.RECONNECTING) {
            ClientConnectState.RECONNECTING
        } else {
            ClientConnectState.CONNECTING
        }
        bootstrap.connect(config.host, config.port).addListener(ChannelFutureListener { future ->
            if (!future.isSuccess) {
                if (onConnectFailed != null) {
                    onConnectFailed.run()
                } else {
                    state = ClientConnectState.CONNECT_FAILED
                }
                return@ChannelFutureListener
            }
            connectSuccess(future, markConnectedImmediately = true)
            onConnectSuccess?.run()
        })
    }

    /**
     * 连接断开后持续重连，避免长时间 Suspend All 断点放行后无法自动恢复。
     */
    private fun scheduleReconnect() {
        if (!started.get()) {
            return
        }
        val delaySeconds = nextReconnectDelaySeconds()
        state = ClientConnectState.RECONNECTING
        group.schedule({
            if (!started.get()) {
                return@schedule
            }
            bootstrap.connect(config.host, config.port).addListener(ChannelFutureListener { future ->
                if (future.isSuccess) {
                    connectSuccess(future, markConnectedImmediately = false)
                } else {
                    scheduleReconnect()
                }
            })
        }, delaySeconds, TimeUnit.SECONDS)
    }

    private fun nextReconnectDelaySeconds(): Long {
        retryCount++
        return if (retryCount <= FAST_RETRY_COUNT) {
            FAST_RETRY_DELAY_SECONDS
        } else {
            SLOW_RETRY_DELAY_SECONDS
        }
    }

    /**
     * 记录新通道，并在 closeFuture 上挂载下一轮重连。
     */
    private fun connectSuccess(future: ChannelFuture, markConnectedImmediately: Boolean) {
        channel = future.channel()
        channelActiveListeners.forEach { listener -> listener() }
        if (markConnectedImmediately) {
            state = ClientConnectState.CONNECTED
        }
        retryCount = 0
        channel?.closeFuture()?.addListener(ChannelFutureListener {
            channel = null
            if (started.get()) {
                scheduleReconnect()
            }
        })
    }

    /**
     * 重连时 TCP 握手成功不代表 agent 已恢复，收到应用层包后才切回已连接。
     */
    fun markApplicationReady() {
        if (state == ClientConnectState.RECONNECTING || state == ClientConnectState.CONNECTING) {
            state = ClientConnectState.CONNECTED
        }
    }

    val isActive: Boolean
        get() = state == ClientConnectState.CONNECTED && isChannelActive

    val isChannelActive: Boolean
        get() {
            val ch = channel
            return ch != null && ch.isActive
        }

    /**
     * 判断客户端是否仍保留可用的事件循环，关闭后需要新建实例才能再次连接。
     */
    val canConnect: Boolean
        get() = started.get()

    fun send(packet: Packet) {
        val ch = channel
        if (ch == null || !ch.isActive) {
            throw IllegalStateException("Netty client not connected")
        }
        ch.writeAndFlush(packet)
    }

    fun stop() {
        shutdown(ClientConnectState.STOPPED)
    }

    fun disconnect() {
        shutdown(ClientConnectState.DISCONNECTED)
    }

    /**
     * 外层 attach 流程失败时显式结束连接，避免 UI 长时间停留在连接中。
     */
    fun markConnectFailed() {
        shutdown(ClientConnectState.CONNECT_FAILED)
    }

    private fun shutdown(finalState: ClientConnectState) {
        if (!started.getAndSet(false)) {
            state = finalState
            return
        }
        state = finalState
        try {
            channel?.close()
            channel = null
        } catch (_: Exception) {
        }
        if (::group.isInitialized) {
            group.shutdownGracefully()
        }
    }

    private companion object {
        private const val FAST_RETRY_COUNT = 10
        private const val FAST_RETRY_DELAY_SECONDS = 5L
        private const val SLOW_RETRY_DELAY_SECONDS = 30L
    }
}
