package io.github.future0923.debug.tools.idea.ui.table

import com.intellij.ui.table.JBTable
import io.github.future0923.debug.tools.idea.ui.table.definition.DataType
import io.github.future0923.debug.tools.idea.ui.table.listener.TableDataChangeListener
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue

/**
 * @author future0923
 */
interface TableOperator<T : KeyValue> {

    /**
     * 获取表格对象
     *
     * @return 表格对象
     */
    fun getTable(): JBTable

    /**
     * 获取表格数据
     *
     * @param dataType 数据类型
     * @return 表格数据
     */
    fun getTableData(dataType: DataType = DataType.ALL): List<T>

    /**
     * 获取Pair数据
     *
     * @return 表格数据
     */
    fun getPairData(dataType: DataType = DataType.ALL): List<T>

    /**
     * 获取表格数据
     *
     * @param dataType 数据类型
     * @return 表格数据
     */
    fun getData(dataType: DataType = DataType.ALL): List<T>

    fun getInstance(enable: Boolean, key: String, value: String): T

    /**
     * 在指定行号处新增一行记录
     *
     * @param row  新增位置的行号
     * @param data 新增的行数据
     */
    fun insertRowData(row: Int, data: Array<Any?>)

    /**
     * 在表格末尾新增一行记录
     *
     * @param data 新增的行数据
     */
    fun addRowData(data: Array<Any?>)

    /**
     * 设置指定行号位置的整行数据
     *
     * @param row  要设置的行号
     * @param data 要设置的行数据
     */
    fun setValueAt(row: Int, data: Array<Any?>)

    /**
     * 设置指定行号位置的单元格数据
     *
     * @param row    要设置的行号
     * @param column 要设置的列号
     * @param data   要设置的单元格数据
     */
    fun setValueAt(row: Int, column: Int, data: Any?)

    /**
     * 获取指定行号位置的指定列数据
     *
     * @param row    获取的行号
     * @param column 获取的列号
     * @return 获取到的数据
     */
    fun getValueAt(row: Int, column: Int): Any?

    /**
     * 删除选中的行
     */
    fun removeSelectRow()

    /**
     * 删除所有行
     */
    fun removeAllRow()

    /**
     * 停止表单元格编辑
     */
    fun stopCellEditing()

    /**
     * 添加数据改变监听器
     *
     * @param listener 数据改变监听器
     */
    fun addDataChangeListener(listener: TableDataChangeListener)

    /**
     * 获取当前表格是否显示
     *
     * @return 当前表格是否显示
     */
    fun currentShowTable(): Boolean
}