package com.smith.read2translate

import android.content.Context

internal class DeepLCredentialStore(context: Context) {
    private val storage = EncryptedTranslationKeyStore(context, "translation_provider", "read2translate.deepl")

    fun savedPlan(): DeepLPlan? = storage.savedSetting()?.let(DeepLPlan::valueOf)

    fun load(): DeepLCredentials? = storage.load()?.let { DeepLCredentials(it.key, DeepLPlan.valueOf(it.setting)) }

    fun save(key: String, plan: DeepLPlan) = storage.save(key, plan.name)

    fun remove() = storage.remove()
}
