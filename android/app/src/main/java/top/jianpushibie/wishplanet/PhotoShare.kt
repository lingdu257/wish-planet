package top.jianpushibie.wishplanet

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * User-initiated sharing only. No library enumeration, persistent URI grant,
 * scheduled worker, automatic recipient, or network transfer by Wish Planet.
 */
@Composable
internal fun PhotoSharePage(admin: Boolean, enabled: Boolean) {
    if (admin) {
        Panel {
            Text("共享照片", fontWeight = FontWeight.Bold)
            Text("云端照片管理尚未部署。只有照片所有者明确共享的照片才可进入管理中心。")
            Text("管理员不能读取对方手机相册，也不能远程开启共享。")
        }
        return
    }
    val context = LocalContext.current
    var selected by remember { mutableStateOf(emptyList<Uri>()) }
    var confirming by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { result ->
        if (result.isNotEmpty()) {
            selected = result.filter { it.scheme == "content" }.distinct().take(20)
            message = if (selected.isEmpty()) "未选择可共享的照片。" else ""
        }
    }
    Panel {
        Text("照片分享", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("只有你主动选择的照片才会被本应用临时访问。选择照片不会自动上传。")
        Text("本开发版尚未部署云端相册。你可以通过系统分享菜单自行选择接收方。")
        Text("已选择 ${selected.size} 张 · 最多20张")
        Button(
            onClick = {
                try {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } catch (_: Exception) { message = "无法打开系统照片选择器。" }
            },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        ) { Text("打开系统照片选择器") }
        OutlinedButton(
            onClick = { selected = emptyList(); message = "已清除本次选择。" },
            enabled = enabled && selected.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("清除选择") }
        Button(
            onClick = { confirming = true },
            enabled = enabled && selected.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("手动分享所选照片") }
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.secondary)
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("确认手动分享") },
            text = {
                Text("即将打开系统分享菜单。你将自行选择接收方；对方保存的副本可能无法收回。心愿乐园不会将这些照片自动上传到服务器。")
            },
            confirmButton = {
                TextButton(
                    enabled = enabled && selected.isNotEmpty(),
                    onClick = {
                        confirming = false
                        try {
                            val images = ArrayList(selected)
                            val clip = ClipData.newUri(context.contentResolver, "所选照片", images.first())
                            images.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
                            val share = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                type = "image/*"
                                putParcelableArrayListExtra(Intent.EXTRA_STREAM, images)
                                clipData = clip
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "选择接收方"))
                            selected = emptyList()
                            message = "已打开系统分享菜单；是否发送由你在接收应用内决定。"
                        } catch (_: Exception) {
                            message = "无法打开分享菜单，照片未由本应用上传。"
                        }
                    }
                ) { Text("选择接收方") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("取消") } }
        )
    }
}
