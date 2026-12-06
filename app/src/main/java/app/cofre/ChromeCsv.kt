package app.cofre

import java.io.BufferedReader
import java.util.Locale

internal object ChromeCsv {
    private const val MAX_INPUT = 4_000_000
    private const val MAX_ROWS = 10_001
    private const val MAX_COLUMNS = 32

    private enum class State { Start, Plain, Quoted, AfterQuote }

    fun read(reader: BufferedReader): List<LoginCandidate> {
        val rows = parse(reader)
        val header = rows.firstOrNull()?.map { it.trim().lowercase(Locale.ROOT) } ?: return emptyList()
        val url = header.indexOf("url")
        val username = header.indexOf("username")
        val password = header.indexOf("password")
        require(url >= 0 && username >= 0 && password >= 0)
        val title = header.indexOf("name")
        return rows.drop(1).mapNotNull { row ->
            val secret = row.getOrNull(password).orEmpty()
            val address = row.getOrNull(url).orEmpty().trim()
            val site = address.ifEmpty { row.getOrNull(title).orEmpty().trim() }
            if (site.isEmpty() || secret.isEmpty()) return@mapNotNull null
            LoginCandidate(site, row.getOrNull(username).orEmpty(), secret)
        }
    }

    private fun parse(reader: BufferedReader): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var state = State.Start
        var remaining = MAX_INPUT
        var afterCarriageReturn = false

        fun finishField() {
            require(row.size < MAX_COLUMNS)
            row.add(field.toString())
            field.clear()
            state = State.Start
        }
        fun finishRow() {
            finishField()
            if (row.any { it.isNotEmpty() }) {
                require(rows.size < MAX_ROWS)
                rows.add(row.toList())
            }
            row.clear()
        }

        while (true) {
            val value = reader.read()
            if (value < 0) break
            require(remaining-- > 0)
            val ch = value.toChar()
            if (remaining == MAX_INPUT - 1 && ch == '\uFEFF') continue
            if (afterCarriageReturn) {
                afterCarriageReturn = false
                if (ch == '\n') continue
            }
            if (state == State.Quoted) {
                if (ch == '"') state = State.AfterQuote else field.append(ch)
                continue
            }
            when {
                ch == '"' && state == State.Start -> state = State.Quoted
                ch == '"' && state == State.AfterQuote -> {
                    field.append('"')
                    state = State.Quoted
                }
                ch == ',' -> finishField()
                ch == '\n' || ch == '\r' -> {
                    finishRow()
                    afterCarriageReturn = ch == '\r'
                }
                state == State.Start || state == State.Plain -> {
                    require(ch != '"')
                    field.append(ch)
                    state = State.Plain
                }
                else -> throw IllegalArgumentException("Invalid CSV")
            }
        }
        require(state != State.Quoted)
        if (state != State.Start || row.isNotEmpty()) finishRow()
        return rows
    }
}
