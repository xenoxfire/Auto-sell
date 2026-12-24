package com.example

import com.example.core.BotConfig
import com.example.core.ColumnOverrides
import com.example.core.GoogleSheetClient
import com.example.core.TelegramBotClient
import com.example.core.TotpGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetPilotCoreTest {

    @Test
    fun totp_rfc6238KnownVectorAndNormalization() {
        // RFC 6238 test secret: "12345678901234567890" -> Base32 GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ
        // At t = 59s, SHA1 TOTP (6 digits) = 287082
        val raw = TotpGenerator.generate("gezd gnbv gy3t qojq gezd gnbv gy3t qojq", nowMs = 59_000L)
        assertNotNull(raw)
        assertEquals("287082", raw!!.code)

        val uri = "otpauth://totp/Test:user@example.com?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&period=30&digits=6"
        val fromUri = TotpGenerator.generate(uri, nowMs = 59_000L)
        assertNotNull(fromUri)
        assertEquals("287082", fromUri!!.code)
    }

    @Test
    fun telegram_splitLongMessagePreservesEveryWord() {
        val original = (1..3200).joinToString(" ") { "word$it" }
        val chunks = TelegramBotClient.splitMessageSafely(original, maxLength = 3900)
        assertTrue("Expected multiple chunks for 3200 words", chunks.size > 1)
        assertTrue(chunks.all { it.length <= 3900 })
        // Rejoining exact chunks reconstructs original character-for-character
        assertEquals(original, chunks.joinToString(""))
    }

    @Test
    fun telegram_parseMonospaceChipsStrictlyRespectsEntitiesAndMapsLogin() {
        val text = "First name: Rahim\nLogin: rahim_99\nRoll: 42\nPlain: ignore_me"
        val firstStart = text.indexOf("Rahim")
        val loginStart = text.indexOf("rahim_99")
        val rollStart = text.indexOf("42")
        val entities = listOf(
            TelegramBotClient.MessageEntity("code", firstStart, "Rahim".length),
            TelegramBotClient.MessageEntity("code", loginStart, "rahim_99".length),
            TelegramBotClient.MessageEntity("code", rollStart, "42".length)
        )
        val chips = TelegramBotClient.parseMonospaceChips(
            text = text,
            entities = entities,
            showKeys = listOf("First name", "Login", "Roll", "Plain")
        )
        assertEquals(3, chips.size)
        assertEquals("First name", chips[0].displayLabel)
        assertEquals("Rahim", chips[0].value)
        assertEquals(BotConfig.SECOND_NAME_UI_LABEL, chips[1].displayLabel)
        assertEquals("rahim_99", chips[1].value)
        assertEquals("Roll", chips[2].displayLabel)
        assertEquals("42", chips[2].value)

        assertEquals("rahim_99", TelegramBotClient.extractSecondNameValue(text, entities))
    }

    @Test
    fun sheet_columnDetectionAndNextFreeRowRules() {
        val headers = listOf("Name", "ID", "2FA", "Note")
        val resolved = GoogleSheetClient.resolveColumns(headers, "2FA", ColumnOverrides())
        assertEquals(0, resolved.colAIndex)
        assertEquals(1, resolved.colBIndex)
        assertEquals(2, resolved.twoFaIndex)
        assertEquals(4, resolved.resultIndex)  // First col after last heading ("Note" at 3)
        assertEquals(5, resolved.payloadIndex)
        assertEquals(6, resolved.statusIndex)
        assertEquals(7, resolved.timeIndex)

        val rows = listOf(
            headers,
            listOf("A1", "B1", "SEC1", "", "u1", "p1", "✅ Complete", "t1"), // Row 2 used
            listOf("A2", "B2", "SEC2", "", "", "", "", ""),                     // Row 3 unused BEFORE last used
            listOf("A3", "B3", "SEC3", "", "u3", "p3", "❎ Cancel", "t3"),   // Row 4 LAST used
            listOf("A4", "B4", "SEC4", "", "", "", "", "")                      // Row 5 should be picked!
        )
        val nextRow = GoogleSheetClient.findNextFreeRow(rows, statusColIndex = 6)
        assertEquals(5, nextRow)
    }

    @Test
    fun sheet_csvParserHandlesQuotedCommasAndEscapedQuotes() {
        val csv = "ColA,ColB,2FA\n\"Hello, \"\"World\"\"\",\"Line1\nLine2\",JBSWY3DPEHPK3PXP"
        val parsed = GoogleSheetClient.parseCsv(csv)
        assertEquals(2, parsed.size)
        assertEquals("Hello, \"World\"", parsed[1][0])
        assertEquals("Line1\nLine2", parsed[1][1])
        assertEquals("JBSWY3DPEHPK3PXP", parsed[1][2])
    }

    @Test
    fun tdlib_parseBotUsernameAndFloodWait() {
        assertEquals("boss_work_bot", com.example.core.TdLibClient.parseBotUsername("https://t.me/boss_work_bot"))
        assertEquals("boss_work_bot", com.example.core.TdLibClient.parseBotUsername("t.me/boss_work_bot?start=123"))
        assertEquals("boss_work_bot", com.example.core.TdLibClient.parseBotUsername("@boss_work_bot"))
        assertEquals("boss_work_bot", com.example.core.TdLibClient.parseBotUsername("boss_work_bot"))
        assertEquals(null, com.example.core.TdLibClient.parseBotUsername("https://example.com/nope"))

        assertEquals(35, com.example.core.TdLibClient.extractFloodWaitSeconds("429: Too Many Requests: retry after 35"))
        assertEquals(12, com.example.core.TdLibClient.extractFloodWaitSeconds("FLOOD_WAIT_12"))
        assertEquals(null, com.example.core.TdLibClient.extractFloodWaitSeconds("400: CHAT_ID_INVALID"))
    }

    @Test
    fun automation_loginLabelAndMatchingHelpers() {
        assertEquals("Login", BotConfig.SECOND_NAME_UI_LABEL)
        assertEquals("Login", BotConfig.displayLabelFor("Login"))
        assertEquals("First name", BotConfig.displayLabelFor("  First name  "))

        val parsed = BotConfig.parseNameList("Log in, Login\n Log In , ,  ")
        assertEquals(listOf("Log in", "Login", "Log In"), parsed)

        assertEquals(
            "938383",
            com.example.service.AutoPasteAccessibilityService.normalizeCompact(" 938 383\n")
        )
        assertEquals(
            "login",
            com.example.service.AutoPasteAccessibilityService.normalizeCompact("Log In")
        )
    }
}
