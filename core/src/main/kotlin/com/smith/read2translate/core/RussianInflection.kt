package com.smith.read2translate.core

import java.util.Locale

private val russianWord = Regex("[а-яё]+")

// Match common noun and adjective forms that share a base and a declension.
private val endingsByDeclension = listOf(
    setOf("", "а", "у", "ом", "е", "ы", "и", "ов", "ам", "ами", "ах"),
    setOf("а", "ы", "и", "е", "у", "ой", "ою", "", "ам", "ами", "ах"),
    setOf("о", "а", "у", "ом", "е", "", "ам", "ами", "ах"),
    setOf("ь", "и", "ью", "ей", "ям", "ями", "ях"),
    setOf("ь", "й", "я", "ю", "ем", "е", "и", "ей", "ев", "ям", "ями", "ях"),
    setOf("я", "и", "е", "ю", "ей", "ею", "ь", "ям", "ями", "ях"),
    setOf("е", "ё", "я", "ю", "ем", "ём", "ей", "ям", "ями", "ях"),
    setOf("ый", "ой", "ая", "ое", "ую", "ою", "ого", "ому", "ым", "ом", "ые", "ых", "ыми"),
    setOf("ий", "яя", "ее", "юю", "ей", "ею", "его", "ему", "им", "ем", "ие", "их", "ими"),
)

internal fun sameRussianWordForm(first: String, second: String): Boolean {
    val a = first.lowercase(Locale.ROOT)
    val b = second.lowercase(Locale.ROOT)
    if (!russianWord.matches(a) || !russianWord.matches(b)) return false
    val commonLength = a.commonPrefixWith(b).length
    for (length in commonLength downTo 3) {
        val firstEnding = a.substring(length)
        val secondEnding = b.substring(length)
        if (endingsByDeclension.any { firstEnding in it && secondEnding in it }) return true
    }
    return false
}
