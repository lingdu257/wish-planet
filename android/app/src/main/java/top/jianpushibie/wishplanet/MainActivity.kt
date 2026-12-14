package top.jianpushibie.wishplanet

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import javax.net.ssl.HttpsURLConnection

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Color(0xFF805DA0),
                secondary = Color(0xFF507D93),
                background = Color(0xFFF9F4FA),
                surface = Color.White,
                onSurface = Color(0xFF30263A)
            )) { WishPlanet() }
        }
    }
}

private data class Snapshot(
    val wallet: JSONObject,
    val rules: JSONObject,
    val progress: JSONObject,
    val orders: JSONArray,
    val cards: JSONObject
) {
    val admin get() = wallet.has("budget")
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private class ReadApi(base: String, private val token: String) {
    private val root: String
    init {
        val u = URI(base.trim())
        require(u.scheme == "https" && u.host != null && u.userInfo == null &&
                u.query == null && u.fragment == null && token.length >= 32)
        root = u.toASCIIString().trimEnd('/')
    }
    private fun get(path: String): String {
        val c = URI(root + path).toURL().openConnection() as HttpsURLConnection
        return try {
            c.instanceFollowRedirects = false
            c.connectTimeout = 8000
            c.readTimeout = 12000
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Accept", "application/json")
            if (c.responseCode != 200) throw IllegalStateException("HTTP " + c.responseCode)
            c.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val result = StringBuilder()
                val buf = CharArray(4096)
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    result.append(buf, 0, n)
                    if (result.length > 2_000_000) error("Response too large")
                }
                result.toString()
            }
        } finally { c.disconnect() }
    }
    suspend fun load(): Snapshot = withContext(Dispatchers.IO) {
        Snapshot(JSONObject(get("/wallet")), JSONObject(get("/rules")),
            JSONObject(get("/progress")), JSONArray(get("/orders")),
            JSONObject(get("/game/cards")))
    }
}

@Composable
private fun WishPlanet() {
    var base by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var snapshot by remember { mutableStateOf<Snapshot?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    fun refresh() {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try { snapshot = ReadApi(base, token).load() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { snapshot = null; error = "连接未成功，请检查 HTTPS 地址、授权及服务器状态。" }
            finally { busy = false }
        }
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(12.dp))
            Text("心愿乐园", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("原生安卓开发预览 · RC5", color = MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.height(12.dp))
            val data = snapshot
            if (data == null) {
                Panel {
                    Text("连接测试服务器", fontWeight = FontWeight.Bold)
                    Text("仅限你有权访问的服务器。开发令牌只保存在当前会话，不写入磁盘。")
                    OutlinedTextField(base, { base = it }, label = { Text("HTTPS API 地址") },
                        singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(token, { token = it }, label = { Text("开发访问令牌") },
                        singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth())
                    Button(onClick = { refresh() }, enabled = !busy && base.isNotBlank() && token.length >= 32,
                        modifier = Modifier.fillMaxWidth()) { Text(if (busy) "正在读取…" else "连接并读取") }
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(12.dp))
                Text("本版为只读联调客户端，不包含照片采集、自动上传、交易或抽奖执行功能。")
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (data.admin) "管理端 · 服务器权限" else "陪玩端 · 服务器权限",
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = { refresh() }, enabled = !busy) { Text("刷新") }
                    TextButton(onClick = { snapshot = null; token = ""; tab = 0 }, enabled = !busy) { Text("退出") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                val titles = listOf("首页","商城","心愿","背包","订单")
                ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                    titles.forEachIndexed { i, title -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title) }) }
                }
                Spacer(Modifier.height(8.dp))
                val prizes = data.rules.optJSONArray("prizes").objects()
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)) {
                    when (tab) {
                        0 -> {
                            item {
                                Column(Modifier.fillMaxWidth().background(
                                    Brush.linearGradient(listOf(Color(0xFF785397), Color(0xFFA788C1))),
                                    RoundedCornerShape(24.dp)).padding(20.dp)) {
                                    Text(data.progress.optJSONObject("honor")?.optString("name") ?: "荣誉等级", color = Color.White)
                                    Spacer(Modifier.height(8.dp))
                                    Text("赏金积分", color = Color.White)
                                    Text((data.wallet.optInt("battle") + data.wallet.optInt("promo")).toString(),
                                        color = Color.White, style = MaterialTheme.typography.displaySmall)
                                    Text("心愿本金积分 " + data.wallet.optInt("heart"), color = Color.White)
                                    if (data.admin) Text("剩余奖励预算积分 " + data.wallet.optInt("budget"), color = Color.White)
                                }
                            }
                            item { Panel {
                                Text("累计战绩", fontWeight = FontWeight.Bold)
                                val s = data.progress.optJSONObject("stats") ?: JSONObject()
                                Text("对局 " + s.optInt("matches") + "  ·  淘汰 " + s.optInt("kills") + "  ·  吃鸡 " + s.optInt("wins"))
                                Text("历史有效战绩积分 " + s.optInt("lifetime"))
                            } }
                            item { Text("成就进度", fontWeight = FontWeight.Bold) }
                            items(data.progress.optJSONArray("achievements").objects()) { a ->
                                Panel { Text(a.optString("title"), fontWeight = FontWeight.Bold)
                                    Text(a.optInt("progress").toString() + " / " + a.optInt("target"))
                                    LinearProgressIndicator(progress = {
                                        (a.optInt("progress").toFloat() / a.optInt("target", 1).coerceAtLeast(1)).coerceIn(0f, 1f)
                                    }, modifier = Modifier.fillMaxWidth())
                                    if (a.optInt("claimable") > 0) Text("可领取 " + a.optInt("claimable") + " 分（本版仅查看）")
                                }
                            }
                        }
                        1 -> {
                            item { Text("全部商城奖励 · 价格及免费概率") }
                            items(prizes) { p -> Panel {
                                Text(p.optString("name"), fontWeight = FontWeight.Bold)
                                Text(p.optInt("points").toString() + " 积分")
                                Text("免费抽中概率 " + (p.optInt("free_ppm") / 10000.0) + "%")
                            } }
                        }
                        2 -> {
                            item { Text("心愿共用余额，兑换后其他进度同步减少。") }
                            items(data.progress.optJSONArray("wishes").objects()) { w ->
                                Panel {
                                    Text(w.optJSONObject("prize")?.optString("name") ?: "心愿", fontWeight = FontWeight.Bold)
                                    LinearProgressIndicator(progress = { (w.optInt("progress") / 100f).coerceIn(0f,1f) },
                                        modifier = Modifier.fillMaxWidth())
                                    Text(w.optInt("progress").toString() + "%")
                                }
                            }
                            item { Text("幸运收藏图鉴", fontWeight = FontWeight.Bold) }
                            items(data.progress.optJSONArray("collection").objects()) { p ->
                                Panel { Text(p.optString("name")); Text(if (p.optBoolean("lit")) "已点亮" else "未点亮") }
                            }
                        }
                        3 -> {
                            val catalog = data.cards.optJSONArray("catalog").objects().associateBy { it.optInt("code") }
                            item { Text("已获得的道具") }
                            items(data.cards.optJSONArray("inventory").objects()) { card ->
                                Panel { Text(catalog[card.optInt("code")]?.optString("name") ?: "道具")
                                    Text(card.optString("state")) }
                            }
                        }
                        4 -> {
                            val names = prizes.associate { it.optString("id") to it.optString("name") }
                            item { Text("奖励兑换与中奖订单") }
                            items(data.orders.objects()) { order -> Panel {
                                Text(names[order.optString("prize")] ?: "奖励", fontWeight = FontWeight.Bold)
                                Text(order.optInt("points").toString() + " 积分 · " + order.optString("state"))
                            } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}
