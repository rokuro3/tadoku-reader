package com.rokuro3.tadoku

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/** 端末内（オフライン）の英→日翻訳。初回だけ翻訳モデル（約30MB）をダウンロードする。 */
object Translator {
    private val client by lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.JAPANESE)
                .build()
        )
    }
    private val lock = Mutex()
    @Volatile var modelReady = false
        private set

    suspend fun ensureModel() = lock.withLock {
        if (!modelReady) {
            client.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            modelReady = true
        }
    }

    suspend fun translate(text: String): String {
        ensureModel()
        return client.translate(text).await()
    }
}
