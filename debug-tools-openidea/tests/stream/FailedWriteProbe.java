package io.github.future0923.debug.tools.server.netty.handler;

import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket;
import io.github.future0923.debug.tools.dependencies.io.netty.channel.ChannelHandlerContext;
import io.github.future0923.debug.tools.dependencies.io.netty.channel.ChannelInboundHandlerAdapter;
import io.github.future0923.debug.tools.dependencies.io.netty.channel.ChannelOutboundHandlerAdapter;
import io.github.future0923.debug.tools.dependencies.io.netty.channel.ChannelPromise;
import io.github.future0923.debug.tools.dependencies.io.netty.channel.embedded.EmbeddedChannel;
import io.github.future0923.debug.tools.server.utils.DebugToolsResultUtils;
import java.io.IOException;

/** Force the precise race in which isActive() succeeds, but the outbound write later fails. */
public class FailedWriteProbe {
    public static void main(String[] args) {
        ChannelPromise[] pending = new ChannelPromise[1];
        EmbeddedChannel channel = new EmbeddedChannel(new ChannelOutboundHandlerAdapter() {
            @Override public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
                pending[0] = promise;
            }
        }, new ChannelInboundHandlerAdapter());
        try {
            var registry = new RunTargetMethodResponseRegistry();
            var response = new RunTargetMethodResponsePacket();
            response.setIdentity("failed-packet"); response.setOffsetPath("result-root"); response.setTraceOffsetPath("trace-root");
            DebugToolsResultUtils.putCache("result-root", new Object()); DebugToolsResultUtils.putCache("trace-root", new Object());
            new RunTargetMethodResultWriter().writeResponse(channel.pipeline().lastContext(), response, registry);
            if (!registry.find(response.getIdentity()).isPresent() || pending[0] == null) throw new AssertionError("No pending write");
            pending[0].setFailure(new IOException("synthetic transport write failure")); channel.runPendingTasks();
            if (registry.find(response.getIdentity()).isPresent() ||
                    DebugToolsResultUtils.releaseRoot("result-root") || DebugToolsResultUtils.releaseRoot("trace-root"))
                throw new AssertionError("A failed write orphaned its registry entry or roots");
            System.out.println("An active Netty channel's failed write released both roots and its response registry entry.");
        } finally {
            channel.finishAndReleaseAll();
        }
    }
}
