package com.smith.read2translate

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.smith.read2translate.core.TranslationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class ProviderKind(@get:StringRes val label: Int, val isOffline: Boolean = false) {
    NLLB(R.string.provider_local, isOffline = true),
    NLLB_DISTILLED(R.string.provider_nllb_distilled, isOffline = true),
    OPUS(R.string.provider_opus, isOffline = true),
    DEEPL(R.string.provider_deepl),
    AZURE(R.string.provider_azure),
    MYMEMORY(R.string.provider_mymemory),
}

internal data class TranslatorSelection(val online: ProviderKind?, val offline: ProviderKind?)

internal class TranslationProviderSettings(context: Context) {
    private val preferences = context.getSharedPreferences("translation_selection", Context.MODE_PRIVATE)
    private val deepL = DeepLCredentialStore(context)
    private val azure = AzureCredentialStore(context)
    private val nllb = NllbModelStore(context, NllbCheckpoint.FULL)
    private val nllbDistilled = NllbModelStore(context, NllbCheckpoint.DISTILLED)
    private val opus = OpusModelStore(context)

    fun selection(): TranslatorSelection {
        val saved = preferences.getString("online_provider", null) ?: preferences.getString("provider", null)
        val online = if (saved == null && runCatching { deepL.savedPlan() }.getOrNull() != null) {
            ProviderKind.DEEPL
        } else {
            ProviderKind.entries.firstOrNull { !it.isOffline && it.name == saved }
        }
        val savedOffline = preferences.getString("offline_provider", null)
        val offline = if (savedOffline == null) {
            ProviderKind.NLLB.takeIf { preferences.getBoolean("offline_enabled", true) }
        } else {
            ProviderKind.entries.firstOrNull { it.isOffline && it.name == savedOffline }
        }
        return TranslatorSelection(online, offline)
    }

    fun selectOnline(kind: ProviderKind?) {
        require(kind?.isOffline != true)
        preferences.edit { putString("online_provider", kind?.name ?: "NONE") }
    }

    fun selectOffline(kind: ProviderKind?) {
        require(kind == null || kind.isOffline)
        preferences.edit { putString("offline_provider", kind?.name ?: "NONE") }
    }

    suspend fun load(kind: ProviderKind): TranslationProvider? = withContext(Dispatchers.IO) {
        try {
            when (kind) {
                ProviderKind.NLLB -> nllb.readyDirectory()?.let { NllbTranslationProvider(it) }
                ProviderKind.NLLB_DISTILLED -> nllbDistilled.readyDirectory()?.let { NllbTranslationProvider(it) }
                ProviderKind.OPUS -> opus.readyDirectory()?.let { OpusTranslationProvider(it) }
                ProviderKind.DEEPL -> deepL.load()?.let { DeepLTranslationProvider(it) }
                ProviderKind.AZURE -> azure.load()?.let { AzureTranslationProvider(it) }
                ProviderKind.MYMEMORY -> MyMemoryTranslationProvider()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            val problem = if (kind.isOffline) TranslationProblem.LOCAL_STORAGE else TranslationProblem.ONLINE_STORAGE
            throw TranslationException(problem)
        }
    }
}
