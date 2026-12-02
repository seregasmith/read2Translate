package com.smith.read2translate.core

data class CompleteContext(
    val originalTarget: String,
    val targetTranslation: String,
    val originalSentence: String,
    val sentenceTranslation: String,
) {
    val targetStart: Int = originalSentence.indexOf(originalTarget)
}

val sampleContext = CompleteContext(
    originalTarget = "apprehension",
    targetTranslation = "опасение",
    originalSentence = "Despite his apprehension, he decided to enter the building and explore the rooms on the second floor.",
    sentenceTranslation = "Несмотря на свои опасения, он решил войти в здание и осмотреть комнаты на втором этаже.",
)
