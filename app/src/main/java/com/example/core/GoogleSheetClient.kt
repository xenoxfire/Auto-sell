package com.example.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Zero-sign-in Google Sheet reader & writer.
 * - Reading works directly from a "Anyone with the link" Sheet URL via CSV export,
 *   OR from the ready-to-paste Apps Script Web App URL via JSON.
 * - Writing works asynchronously through the Apps Script Web App URL.
 * - Zero heavy libraries: HttpURLConnection + org.json + built-in RFC 4180 CSV parser.
 */
object GoogleSheetClient {
    data class SheetRef(
        val sheetId: String,
        val gid: String
    )

    data class SheetResult<T>(
        val ok: Boolean,
        val data: T? = null,
        val error: String = ""
    )

    private val SHEET_ID_REGEX = Regex("/spreadsheets/d/([a-zA-Z0-9-_]+)")
    private val GID_REGEX = Regex("[#&?]gid=([0-9]+)")

    fun parseSheetRef(url: String): SheetRef? {
        val trimmed = url.trim()
        val id = SHEET_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1) ?: return null
        val gid = GID_REGEX.find(trimmed)?.groupValues?.getOrNull(1) ?: "0"
        return SheetRef(id, gid)
    }

    fun isAppsScriptUrl(url: String): Boolean {
        val trimmed = url.trim().lowercase(Locale.US)
        return trimmed.contains("script.google.com/macros/s/")
    }

    /**
     * Resolves column indices using the app's Sheet Rules:
     * - Row 1 = headings.
     * - Column A (0) and Column B (1) hold values pasted by 👥.
     * - 2FA column = column whose heading matches `twoFaHeader` (default "2FA").
     * - Result = first column after the last column with a non-empty heading.
     * - Payload = Result + 1
     * - Status = Result + 2
     * - Time = Result + 3
     * Manual overrides always take precedence when provided.
     */
    fun resolveColumns(
        headers: List<String>,
        twoFaHeader: String = BotConfig.DEFAULT_TFA_HEADER,
        overrides: ColumnOverrides = ColumnOverrides()
    ): ResolvedColumns {
        val lastNonEmptyIdx = headers.indexOfLast { it.trim().isNotEmpty() }
        val autoResult = (lastNonEmptyIdx + 1).coerceAtLeast(2)
        val target2fa = twoFaHeader.trim()
        val autoTwoFa = if (target2fa.isEmpty()) -1 else {
            headers.indexOfFirst { it.trim().equals(target2fa, ignoreCase = true) }
        }

        val colA = overrides.colAIndex ?: 0
        val colB = overrides.colBIndex ?: 1
        val twoFa = overrides.twoFaIndex ?: autoTwoFa
        val result = overrides.resultIndex ?: autoResult
        val payload = overrides.payloadIndex ?: (result + 1)
        val status = overrides.statusIndex ?: (result + 2)
        val time = overrides.timeIndex ?: (result + 3)

        return ResolvedColumns(
            colAIndex = colA,
            colBIndex = colB,
            twoFaIndex = twoFa,
            resultIndex = result,
            payloadIndex = payload,
            statusIndex = status,
            timeIndex = time,
            headers = headers
        )
    }

    /**
     * Rule: A row is "used" when its status cell contains "✅ Complete" or "❎ Cancel".
     * The next free row is the FIRST row below the LAST used row (1-based Sheet row number).
     * Data starts at Row 2.
     */
    fun findNextFreeRow(
        rows: List<List<String>>,
        statusColIndex: Int,
        completeText: String = BotConfig.STATUS_COMPLETE,
        cancelText: String = BotConfig.STATUS_CANCEL
    ): Int? {
        if (rows.size < 2) return null
        var lastUsedIdx = 0 // 0 = header row (Row 1)
        for (i in 1 until rows.size) {
            val status = rows[i].getOrNull(statusColIndex)?.trim().orEmpty()
            val isUsed = status.contains(completeText, ignoreCase = true) ||
                status.contains(cancelText, ignoreCase = true) ||
                status.contains(BotConfig.STATUS_COMPLETE, ignoreCase = true) ||
                status.contains(BotConfig.STATUS_CANCEL, ignoreCase = true)
            if (isUsed) {
                lastUsedIdx = i
            }
        }
        val nextIdx = lastUsedIdx + 1
        if (nextIdx >= rows.size) return null
        // Verify candidate row has data in at least one cell (skip completely empty trailing rows)
        for (i in nextIdx until rows.size) {
            if (rows[i].any { it.trim().isNotEmpty() }) {
                return i + 1 // Convert to 1-based Sheet row number
            }
        }
        return null
    }

    fun formatTimestamp(nowMs: Long = System.currentTimeMillis()): String {
        val formatter = SimpleDateFormat("dd MMM yyyy, hh:mm:ss a", Locale.US)
        return formatter.format(Date(nowMs))
    }

    fun columnIndexToLetter(index0Based: Int): String {
        if (index0Based < 0) return "?"
        var n = index0Based
        val sb = StringBuilder()
        while (n >= 0) {
            sb.append(('A' + (n % 26)))
            n = (n / 26) - 1
        }
        return sb.reverse().toString()
    }

    suspend fun fetchSheet(
        config: SheetConfig,
        timeoutSec: Int = BotConfig.DEFAULT_SHEET_TIMEOUT_SEC
    ): SheetResult<SheetSnapshot> = withContext(Dispatchers.IO) {
        val timeoutMs = timeoutSec.coerceIn(5, 60) * 1000
        val effectiveScriptUrl = config.scriptUrl.trim().takeIf { isAppsScriptUrl(it) }
            ?: config.sheetUrl.trim().takeIf { isAppsScriptUrl(it) }
        val sheetRef = parseSheetRef(config.sheetUrl)

        // 1. Prefer Apps Script Web App if configured (gives full read+write JSON)
        if (effectiveScriptUrl != null) {
            val gidPart = sheetRef?.gid?.let { "&gid=$it" }.orEmpty()
            val url = if (effectiveScriptUrl.contains('?')) {
                "$effectiveScriptUrl&action=read$gidPart"
            } else {
                "$effectiveScriptUrl?action=read$gidPart"
            }
            val raw = httpRequestFollowRedirects(url, method = "GET", body = null, timeoutMs = timeoutMs)
            if (raw != null) {
                val parsed = parseAppsScriptRead(raw, config)
                if (parsed.ok) return@withContext parsed
                // If script failed and we have a direct Sheet link, surface the script error clearly
                if (sheetRef == null) return@withContext parsed
            } else if (sheetRef == null) {
                return@withContext SheetResult(false, error = "Could not reach Apps Script URL. Check deployment access ('Anyone').")
            }
        }

        // 2. Fallback / direct read via public CSV export (no sign-in needed)
        if (sheetRef != null) {
            val csvUrl = "https://docs.google.com/spreadsheets/d/${sheetRef.sheetId}/export?format=csv&gid=${sheetRef.gid}"
            val csv = httpRequestFollowRedirects(csvUrl, method = "GET", body = null, timeoutMs = timeoutMs)
                ?: return@withContext SheetResult(
                    false,
                    error = "Could not download sheet CSV. Make sure sharing is 'Anyone with the link'."
                )
            if (csv.trimStart().startsWith("<!DOCTYPE html", ignoreCase = true) ||
                csv.trimStart().startsWith("<html", ignoreCase = true)
            ) {
                return@withContext SheetResult(
                    false,
                    error = "Google returned a login page. Set Share → General access → 'Anyone with the link'."
                )
            }
            val rows = parseCsv(csv)
            val headers = rows.firstOrNull().orEmpty()
            val cols = resolveColumns(headers, config.twoFaHeader, config.overrides)
            return@withContext SheetResult(
                ok = true,
                data = SheetSnapshot(
                    headers = headers,
                    rows = rows,
                    resolvedColumns = cols,
                    lastSyncTimeMs = System.currentTimeMillis(),
                    sourceLabel = if (effectiveScriptUrl != null) "CSV (Script error fallback)" else "CSV Link (read-only until Script added)",
                    canWrite = effectiveScriptUrl != null
                )
            )
        }

        SheetResult(false, error = "Paste a valid Google Sheet link or Apps Script Web App URL.")
    }

    suspend fun writeCell(
        config: SheetConfig,
        sheetRow1Based: Int,
        colIndex0Based: Int,
        value: String,
        timeoutSec: Int = BotConfig.DEFAULT_SHEET_TIMEOUT_SEC
    ): SheetResult<Unit> = withContext(Dispatchers.IO) {
        val scriptUrl = config.scriptUrl.trim().takeIf { isAppsScriptUrl(it) }
            ?: config.sheetUrl.trim().takeIf { isAppsScriptUrl(it) }
            ?: return@withContext SheetResult(
                false,
                error = "No Apps Script Web App URL set. Paste the 3-step helper script URL in the Sheet tab to enable writing."
            )

        val gid = parseSheetRef(config.sheetUrl)?.gid
        val payload = JSONObject().apply {
            put("action", "writeCell")
            put("row", sheetRow1Based)
            put("col", colIndex0Based + 1) // Apps Script ranges are 1-based
            put("value", value)
            if (!gid.isNullOrBlank()) put("gid", gid)
        }

        val raw = httpRequestFollowRedirects(
            urlString = scriptUrl,
            method = "POST",
            body = payload.toString(),
            timeoutMs = timeoutSec.coerceIn(5, 60) * 1000
        ) ?: return@withContext SheetResult(false, error = "Network error writing to Apps Script")

        runCatching {
            val json = JSONObject(raw)
            if (json.optBoolean("ok", false)) {
                SheetResult(true, Unit)
            } else {
                SheetResult(false, error = json.optString("error", "Script write failed"))
            }
        }.getOrElse {
            SheetResult(false, error = "Unexpected script response (check deployment is set to 'Anyone').")
        }
    }

    private fun parseAppsScriptRead(raw: String, config: SheetConfig): SheetResult<SheetSnapshot> {
        return runCatching {
            val json = JSONObject(raw)
            if (!json.optBoolean("ok", false)) {
                return@runCatching SheetResult<SheetSnapshot>(
                    false,
                    error = json.optString("error", "Apps Script returned error")
                )
            }
            val rowsJson = json.optJSONArray("rows") ?: JSONArray()
            val rows = ArrayList<List<String>>(rowsJson.length())
            for (r in 0 until rowsJson.length()) {
                val rArr = rowsJson.optJSONArray(r) ?: continue
                val cells = ArrayList<String>(rArr.length())
                for (c in 0 until rArr.length()) {
                    cells.add(rArr.optString(c, ""))
                }
                rows.add(cells)
            }
            val headers = rows.firstOrNull().orEmpty()
            val cols = resolveColumns(headers, config.twoFaHeader, config.overrides)
            val sheetName = json.optString("sheetName", "Sheet1")
            SheetResult(
                ok = true,
                data = SheetSnapshot(
                    headers = headers,
                    rows = rows,
                    resolvedColumns = cols,
                    lastSyncTimeMs = System.currentTimeMillis(),
                    sourceLabel = "Apps Script · $sheetName (Read + Write)",
                    canWrite = true
                )
            )
        }.getOrElse {
            SheetResult(false, error = "Invalid Apps Script response. Make sure 'Who has access' is 'Anyone'.")
        }
    }

    /**
     * Proper RFC 4180 CSV parser supporting quoted fields, escaped quotes (""),
     * commas inside quotes, and multi-line cells.
     */
    internal fun parseCsv(csv: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var currentRow = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val len = csv.length

        while (i < len) {
            val ch = csv[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < len && csv[i + 1] == '"') {
                            field.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        field.append(ch)
                    }
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> {
                    currentRow.add(field.toString())
                    field.setLength(0)
                }
                ch == '\r' -> {
                    if (i + 1 < len && csv[i + 1] == '\n') i++
                    currentRow.add(field.toString())
                    field.setLength(0)
                    rows.add(currentRow)
                    currentRow = ArrayList()
                }
                ch == '\n' -> {
                    currentRow.add(field.toString())
                    field.setLength(0)
                    rows.add(currentRow)
                    currentRow = ArrayList()
                }
                else -> field.append(ch)
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            rows.add(currentRow)
        }
        return rows
    }

    /**
     * Manually follows HTTP 301/302/303/307/308 redirects, converting POST->GET on 302/303
     * (required for Google Apps Script web app responses redirected to googleusercontent.com).
     */
    private fun httpRequestFollowRedirects(
        urlString: String,
        method: String,
        body: String?,
        timeoutMs: Int,
        maxRedirects: Int = 6
    ): String? {
        var currentUrl = urlString
        var currentMethod = method
        var currentBody = body

        for (attempt in 0..maxRedirects) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = currentMethod
                    connectTimeout = 12_000
                    readTimeout = timeoutMs
                    setRequestProperty("Accept", "application/json, text/csv, text/plain, */*")
                    if (currentMethod == "POST" && currentBody != null) {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    }
                }
                if (currentMethod == "POST" && currentBody != null) {
                    OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                        writer.write(currentBody)
                        writer.flush()
                    }
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location") ?: return null
                    val nextUrl = URL(URL(currentUrl), location).toString()
                    conn.disconnect()
                    currentUrl = nextUrl
                    if (code in listOf(301, 302, 303) && currentMethod == "POST") {
                        currentMethod = "GET"
                        currentBody = null
                    }
                    continue
                }
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                if (stream == null) return null
                return BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use {
                    it.readText()
                }
            } catch (_: Exception) {
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }
}
