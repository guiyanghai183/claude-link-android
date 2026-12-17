package com.mobileclaude.app.ui

import android.content.ClipData
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun TranslateGlyph() {
    Box(Modifier.size(38.dp).background(Brush.linearGradient(listOf(Color(0xFF479DFF),Color(0xFF315CD9))),
        RoundedCornerShape(12.dp)),contentAlignment = Alignment.Center) {
        Text("译",fontWeight = FontWeight.SemiBold,color = Color.White,fontSize = 19.sp)
    }
}

@Composable
internal fun TranslationEntry() {
    val model = LocalTranslation.current
    val c = MaterialTheme.colorScheme
    Surface(onClick = model::settings,shape = RoundedCornerShape(20.dp),color = c.surface) {
        Row(Modifier.fillMaxWidth().padding(17.dp),verticalAlignment = Alignment.CenterVertically) {
            TranslateGlyph()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("划词翻译",fontSize = 16.sp,fontWeight = FontWeight.SemiBold)
                Text("千问 3.7 Flash · 英文译为中文",fontSize = 12.sp,color = c.onSurfaceVariant)
            }
            Text(if (model.configured) "已配置" else "设置",color = c.primary,fontSize = 14.sp)
            Text("  ›",fontSize = 21.sp,color = c.onSurfaceVariant)
        }
    }
}

@Composable
internal fun TranslateQuestion(source: String) {
    val model = LocalTranslation.current
    val c = MaterialTheme.colorScheme
    TextButton(onClick = { model.open(source) },enabled = source.isNotBlank(),
        modifier = Modifier.semantics { contentDescription = "翻译整道题目" },
        contentPadding = PaddingValues(horizontal = 10.dp,vertical = 3.dp)) {
        Text("译",color = c.primary,fontSize = 13.sp,fontWeight = FontWeight.Medium,
            modifier = Modifier.background(c.primary.copy(alpha=.09f),RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp,vertical = 4.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TranslationSheet(model: TranslationModel) {
    if (!model.editing && model.original.isBlank()) return
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = model::dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
        containerColor = c.background,shape = RoundedCornerShape(topStart = 28.dp,topEnd = 28.dp)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                TranslateGlyph()
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (model.editing) "划词翻译" else "英语  →  简体中文",fontSize = 18.sp,fontWeight = FontWeight.SemiBold)
                    Text("Qwen3.7-Flash",fontSize = 12.sp,color = c.onSurfaceVariant)
                }
                if (!model.editing) TextButton(model::settings) { Text("设置") }
                IconButton(model::dismiss) { Icon(Icons.Default.Close,"关闭翻译",tint = c.onSurfaceVariant) }
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.weight(1f,fill = false).verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (model.editing) KeySettings(model) else TranslationContent(model)
            }
        }
    }
}

@Composable
private fun KeySettings(model: TranslationModel) {
    var key by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(18.dp),color = c.surface) {
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("阿里云百炼 · 北京",fontWeight = FontWeight.SemiBold,fontSize = 15.sp)
            OutlinedTextField(key,{ if (it.length <= 512) key = it.trim() },
                modifier = Modifier.fillMaxWidth(),singleLine = true,shape = RoundedCornerShape(13.dp),
                label = { Text(if (model.configured) "替换 API Key" else "API Key") },
                placeholder = { Text(if (model.configured) "已保存，粘贴新密钥可替换" else "粘贴百炼 API Key") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password,autoCorrectEnabled = false))
            Text("密钥在本机加密保存。点击翻译时，手机仅将选中文字或整道题发给千问，使用你的 API 额度。",
                color = c.onSurfaceVariant,fontSize = 13.sp,lineHeight = 20.sp)
            if (model.error.isNotEmpty()) Text(model.error,color = c.error,fontSize = 13.sp)
            Button({ model.save(key) }, enabled = key.isNotBlank(),shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(if (model.original.isBlank()) "保存" else "保存并翻译")
            }
        }
    }
    if (model.configured) TextButton({ removing = true }) { Text("移除本机密钥",color = c.error) }
    if (removing) AlertDialog(onDismissRequest = { removing = false },title = { Text("移除翻译密钥？") },
        text = { Text("下次翻译需要重新填写。其他连接和配对不受影响。") },
        confirmButton = { TextButton(model::remove) { Text("移除",color = c.error) } },
        dismissButton = { TextButton({ removing = false }) { Text("取消") } })
}

@Composable
private fun TranslationContent(model: TranslationModel) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    var copied by remember(model.result) { mutableStateOf(false) }
    var expanded by remember(model.original) { mutableStateOf(model.original.length < 350) }
    Surface(color = c.surface,shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 17.dp,vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("中文译文",Modifier.weight(1f),color = c.primary,fontSize = 14.sp,fontWeight = FontWeight.SemiBold)
                if (model.result.isNotBlank()) TextButton({
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("译文",model.result)))
                        copied = true
                        delay(1500)
                        copied = false
                    }
                }) { Text(if (copied) "已复制" else "复制译文",fontSize = 13.sp) }
            }
            when {
                model.busy -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("正在翻译…",color = c.onSurfaceVariant,fontSize = 13.sp)
                }
                model.error.isNotBlank() -> {
                    Text(model.error,color = c.error,fontSize = 14.sp)
                    if (model.original.length <= 12000) TextButton({ model.open(model.original) }) { Text("重试") }
                }
                else -> ReadingText(model.result,font = 17,translate = false)
            }
            HorizontalDivider(Modifier.padding(top = 10.dp),color = c.outline.copy(alpha=.45f))
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Text("英文原文",Modifier.weight(1f),color = c.onSurfaceVariant,fontSize = 14.sp)
                TextButton({ expanded = !expanded }) { Text(if (expanded) "收起" else "展开",fontSize = 13.sp) }
            }
            if (expanded) CompositionLocalProvider(LocalContentColor provides c.onSurfaceVariant) {
                ReadingText(model.original,font = 15,translate = false)
            }
        }
    }
}
