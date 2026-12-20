package com.mobileclaude.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mobileclaude.app.R
import com.mobileclaude.app.data.LabRun

private val queuePrefix = Regex("""^\[(?:夜间正式(?: ← 测试 #\d+)?|日间测试 → #\d+)]\s+""")

internal fun queueTaskName(display: String) = display.replaceFirst(queuePrefix, "").ifBlank { display }

internal fun LabRun.copyNames() = listOf(
    "任务名" to task.ifBlank { name },
    "运行名" to name,
    "项目名" to project,
).filter { it.second.isNotBlank() }.distinctBy { it.second }

internal fun copyName(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
    // Android 13 and above display their own copy confirmation.
    if (Build.VERSION.SDK_INT < 33) {
        Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun CopyNameButton(names: List<Pair<String, String>>) {
    if (names.isEmpty()) return
    val context = LocalContext.current
    var expanded by remember(names) { mutableStateOf(false) }
    val first = names.first()
    Box {
        IconButton(onClick = {
            if (names.size == 1) copyName(context, first.first, first.second) else expanded = true
        }) {
            Icon(
                painterResource(R.drawable.ic_copy_name),
                contentDescription = if (names.size == 1) "复制" + first.first else "选择要复制的名称",
                modifier = Modifier.size(19.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        if (expanded) DropdownMenu(expanded = true, onDismissRequest = { expanded = false }) {
            names.forEach { (label, value) ->
                DropdownMenuItem(
                    text = {
                        androidx.compose.foundation.layout.Column {
                            Text("复制$label")
                            Text(value, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    onClick = { expanded = false; copyName(context, label, value) },
                )
            }
        }
    }
}
