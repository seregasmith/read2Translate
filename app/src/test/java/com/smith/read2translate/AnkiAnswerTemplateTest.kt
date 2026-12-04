package com.smith.read2translate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AnkiAnswerTemplateTest {
    @Test
    fun repairsTheAnkiDroidDefaultWithLiteralNewlines() {
        val original = """{{FrontSide}}\n\n<hr id=answer>\n\n{{Russian}}"""

        val corrected = correctedAnkiAnswerFormat(original)

        assertEquals("{{FrontSide}}<hr id=answer>{{Russian}}", corrected)
    }

    @Test
    fun leavesAnAlreadyCorrectTemplateAlone() {
        assertNull(correctedAnkiAnswerFormat("{{FrontSide}}\n\n<hr id=answer>\n\n{{Russian}}"))
        assertNull(correctedAnkiAnswerFormat("{{FrontSide}}<hr id=answer>{{Russian}}"))
    }

    @Test
    fun leavesCustomTemplatesAlone() {
        assertNull(correctedAnkiAnswerFormat("""{{FrontSide}}\n\n<hr id=answer>\n\n<div>{{Russian}}</div>"""))
    }
}
