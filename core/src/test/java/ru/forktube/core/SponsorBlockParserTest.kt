package ru.forktube.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorBlockParserTest {
    @Test fun parsesValidSegmentsAndIgnoresInvalidEntries() {
        val raw = """
            [
                {"UUID":"s1","category":"sponsor","segment":[10.5, 42.0]},
                {"UUID":"bad","category":"intro","segment":[50.0, 40.0]},
                {"UUID":"s2","category":"selfpromo","segment":[120.0, 135.25]}
            ]
        """.trimIndent()
        val parsed = SponsorBlockClient.parseSegmentsJson(raw)
        assertEquals(2, parsed.size)
        assertEquals("s1", parsed[0].uuid)
        assertEquals(10.5, parsed[0].startSec, 0.001)
        assertEquals(42.0, parsed[0].endSec, 0.001)
        assertEquals("selfpromo", parsed[1].category)
    }

    @Test fun returnsEmptyListForBlankOrMalformedJson() {
        assertTrue(SponsorBlockClient.parseSegmentsJson("").isEmpty())
        assertTrue(SponsorBlockClient.parseSegmentsJson("not-json").isEmpty())
    }
}
