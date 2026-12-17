package com.mobileclaude.app.ui

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mobileclaude.app.security.CredentialVault
import com.mobileclaude.app.translation.*
import kotlinx.coroutines.*

internal val LocalTranslation = staticCompositionLocalOf<TranslationModel> { error("Missing translation host") }

class TranslationModel(application: Application) : AndroidViewModel(application) {
    private val vault = CredentialVault(application)
    private val slot = "question_translation_v1"
    private var task: Job? = null
    var configured by mutableStateOf(readKey() != null)
        private set
    var editing by mutableStateOf(false)
        private set
    var original by mutableStateOf("")
        private set
    var result by mutableStateOf("")
        private set
    var error by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set

    private fun readKey(): String? {
        val bytes = vault.loadSecret(slot) ?: return null
        return try { bytes.decodeToString().takeIf(QwenTranslator::validKey) } finally { bytes.fill(0) }
    }

    fun settings() {
        task?.cancel()
        busy = false
        editing = true
        error = ""
    }

    fun dismiss() {
        task?.cancel()
        original = ""
        result = ""
        error = ""
        busy = false
        editing = false
    }

    fun remove() {
        vault.deleteSecret(slot)
        configured = false
        dismiss()
    }

    fun save(value: String) {
        val key = value.trim()
        if (!QwenTranslator.validKey(key)) {
            error = "请输入完整的 API Key，检查是否有多余空格或换行"
            return
        }
        val bytes = key.encodeToByteArray()
        try {
            vault.saveSecret(slot,bytes)
            configured = true
            editing = false
            if (original.isNotEmpty()) open(original) else dismiss()
        } catch (_: Exception) {
            error = "无法加密保存，请检查手机安全设置"
        } finally { bytes.fill(0) }
    }

    fun open(source: String) {
        if (source.isBlank()) return
        dismiss()
        original = source.trim()
        if (original.length > QwenTranslator.LIMIT) {
            error = "选中文字超过 12,000 字，请分段翻译"
            return
        }
        val input = original
        busy = true
        task = viewModelScope.launch {
            try {
                val q = withContext(Dispatchers.Default) { ProtectedQuestion(input) }
                if (q.onlyMath) {
                    result = input
                    return@launch
                }
                val key = withContext(Dispatchers.IO) { readKey() }
                if (key == null) {
                    configured = false
                    editing = true
                    return@launch
                }
                result = withContext(Dispatchers.IO) { QwenTranslator.translate(q,key) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: TranslationError) {
                error = e.message.orEmpty()
            } catch (_: Exception) {
                error = "暂时连不上千问，请检查网络后重试"
            } finally {
                if (isActive) busy = false
            }
        }
    }
}
