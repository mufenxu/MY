package cn.pxyb.mycontrol.data

import java.io.ByteArrayInputStream
import java.io.StringReader
import java.time.LocalDate
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXException

internal data class ExpenseStatementSheet(val rows: List<List<String>>, val excelEpoch: LocalDate? = null)

private val worksheetName = Regex("xl/worksheets/sheet[0-9]+\\.xml")
private const val MAX_WORKBOOK_XML_BYTES = 24 * 1024 * 1024
private const val MAX_STATEMENT_COLUMNS = 128

internal fun readExpenseWorkbook(bytes: ByteArray): List<ExpenseStatementSheet> {
  val xml = mutableMapOf<String, String>()
  var remaining = MAX_WORKBOOK_XML_BYTES
  try {
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
      var entry = zip.nextEntry
      while (entry != null) {
        val payload = zip.readExpenseBytes(remaining) { ExpenseStatementException("表格解压后超过 24 MB。") }
        remaining -= payload.size
        val name = entry.name
        if (name == "xl/sharedStrings.xml" || name == "xl/workbook.xml" || worksheetName.matches(name)) {
          xml[name] = payload.toString(Charsets.UTF_8)
        }
        entry = zip.nextEntry
      }
    }
  } catch (_: ZipException) {
    throw ExpenseStatementException("请先在手机上解压账单，再选择其中的 CSV 或 XLSX 文件。")
  }
  val sheets = xml.keys.filter(worksheetName::matches).sorted()
  if (sheets.isEmpty()) throw ExpenseStatementException("请先解压下载的账单，再选择 CSV 或 XLSX 文件。")
  try {
    val shared = xml["xl/sharedStrings.xml"]?.let { source -> parseWorkbookXml(source).elements("si").map { it.cellText() } }.orEmpty()
    val date1904 = xml["xl/workbook.xml"]?.let { source ->
      parseWorkbookXml(source).elements("workbookPr").firstOrNull()?.getAttribute("date1904") in setOf("1", "true")
    } ?: false
    val epoch = if (date1904) LocalDate.of(1904, 1, 1) else LocalDate.of(1899, 12, 30)
    return sheets.map { name ->
      val rows = parseWorkbookXml(xml.getValue(name)).elements("row").map { row ->
        val values = mutableListOf<String>()
        row.elements("c").forEach cellLoop@{ cell ->
          val letters = cell.getAttribute("r").takeWhile { it in 'A'..'Z' }
          if (letters.length > 3) throw ExpenseStatementException("账单表格的列号无效。")
          val index = if (letters.isEmpty()) values.size else letters.fold(0) { col, char -> col * 26 + (char - 'A' + 1) } - 1
          if (index !in 0..16_383) throw ExpenseStatementException("账单表格的列号无效。")
          if (index >= MAX_STATEMENT_COLUMNS) return@cellLoop
          while (values.size <= index) values.add("")
          val value = cell.elements("v").firstOrNull()?.textContent.orEmpty()
          values[index] = when (cell.getAttribute("t")) {
            "s" -> shared.getOrNull(value.toIntOrNull() ?: -1).orEmpty()
            "inlineStr" -> cell.cellText()
            else -> value
          }
        }
        values
      }
      ExpenseStatementSheet(rows, epoch)
    }
  } catch (_: SAXException) {
    throw ExpenseStatementException("XLSX 账单的表格内容无法读取。")
  }
}

private fun parseWorkbookXml(source: String): Element {
  if ("<!DOCTYPE" in source) throw ExpenseStatementException("表格包含不受支持的 XML 结构。")
  val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
  val builder = factory.newDocumentBuilder()
  builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
  return builder.parse(InputSource(StringReader(source))).documentElement
}

private fun Element.elements(name: String): List<Element> {
  val nodes = getElementsByTagNameNS("*", name)
  return List(nodes.length) { nodes.item(it) as Element }
}

private fun Element.cellText(): String = elements("t").joinToString("") { it.textContent }
