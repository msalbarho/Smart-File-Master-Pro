package com.smartfilemaster.pro.docs

data class CsvTableData(
    val delimiter: Char,
    val rows: List<List<String>>,
    val maxColumns: Int,
)

/**
 * Lossless RFC-4180 CSV/TSV parser and serializer.
 * Preserves exact string representations (leading zeros, identifiers, empty fields, embedded line breaks).
 */
object CsvTableParser {

    fun detectDelimiter(text: String, fileName: String): Char {
        if (fileName.endsWith(".tsv", ignoreCase = true)) return '\t'
        val firstLine = text.lineSequence().firstOrNull { it.isNotEmpty() } ?: return ','
        var inQuotes = false
        var commas = 0
        var tabs = 0
        var semis = 0
        for (ch in firstLine) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                !inQuotes && ch == ',' -> commas++
                !inQuotes && ch == '\t' -> tabs++
                !inQuotes && ch == ';' -> semis++
            }
        }
        return when {
            tabs > commas && tabs >= semis && tabs > 0 -> '\t'
            semis > commas && semis > 0 -> ';'
            else -> ','
        }
    }

    fun parse(text: String, delimiter: Char): CsvTableData {
        if (text.isEmpty()) return CsvTableData(delimiter, emptyList(), 0)
        val rows = ArrayList<List<String>>()
        var currentRow = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')

        while (i < normalized.length) {
            val ch = normalized[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < normalized.length && normalized[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    delimiter -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = ArrayList()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }

        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            rows.add(currentRow)
        }

        val maxCols = rows.maxOfOrNull { it.size } ?: 0
        return CsvTableData(delimiter = delimiter, rows = rows, maxColumns = maxCols)
    }

    fun serialize(rows: List<List<String>>, delimiter: Char): String {
        return rows.joinToString("\n") { row ->
            row.joinToString(delimiter.toString()) { cell ->
                val needsQuotes = cell.contains(delimiter) ||
                    cell.contains('"') ||
                    cell.contains('\n') ||
                    cell.contains('\r')
                if (!needsQuotes) {
                    cell
                } else {
                    "\"${cell.replace("\"", "\"\"")}\""
                }
            }
        }
    }
}
