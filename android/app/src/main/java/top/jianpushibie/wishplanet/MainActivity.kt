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
import androidx.compose.ui.platform.LocalContext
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
    val cards: JSONObject,
    val draws: JSONArray,
    val fees: JSONArray,
    val refunds: JSONArray,
    val plans: JSONArray,
    val latestMatch: JSONObject,
    val offers: JSONArray,
    val vault: JSONArray,
    val messages: JSONObject,
    val spin: JSONObject
) {
    val admin get() = wallet.has("budget")
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private class SessionRequired : Exception()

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
            if (c.responseCode == 401) throw SessionRequired()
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
            JSONObject(get("/game/cards")), JSONArray(get("/draws")),
            JSONArray(get("/fees")), JSONArray(get("/refunds")), JSONArray(get("/game/plans")),
            JSONObject(get("/game/latest-match")), JSONArray(get("/game/offers")), JSONArray(get("/game/vault")), JSONObject(get("/messages")), JSONObject(get("/spin")))
    }
}

@Composable
private fun WishPlanet() {
    var base by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") } // role login code
    var session by remember { mutableStateOf("") }
    var snapshot by remember { mutableStateOf<Snapshot?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    var pending by remember { mutableStateOf<PendingAction?>(null) }
    var confirmation by remember { mutableStateOf<PendingAction?>(null) }
    var notice by remember { mutableStateOf("") }
    fun propose(path: String, body: JSONObject, label: String) {
        if (!busy && pending == null && confirmation == null)
            confirmation = PendingAction(path, body.toString(), label)
    }
    fun execute(action: PendingAction) {
        if (busy || (pending != null && pending != action)) return
        val address = base
        if (session.isBlank()) { error = "请先重新登录，原请求仍保留。"; return }
        val credential = session
        val loginCode = token
        pending = action
        confirmation = null
        busy = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val store = ActionStore(context, address, loginCode)
                withContext(Dispatchers.IO) { store.save(action) }
                when (val reply = sendAction(address, credential, action)) {
                    is ActionReply.Success -> {
                        val prize = reply.value.optJSONObject("prize")?.optString("name").orEmpty()
                        val receipt = when {
                            action.path == "/draw/custom" && reply.value.optString("state") == "offer" ->
                                "抽中兑换机会：$prize（尚未扣积分）"
                            action.path == "/draw/custom" && reply.value.optString("state") == "miss" ->
                                "本次未抽中，未扣积分。"
                            action.path == "/draw/free" && prize.isBlank() ->
                                "本次未抽中实物，安慰积分 " + reply.value.optInt("comfort")
                            prize.isNotBlank() -> "服务器返回奖励：$prize"
                            action.path == "/spin/claim" && reply.value.optString("kind") == "truth" -> "抽中真心话：" + (if(reply.value.optString("asker")=="admin") "老板提问（可跳过）" else "陪玩提问（可跳过）")
                            action.path == "/spin/claim" -> "抽中 "+reply.value.optInt("points")+" 积分；本次记录已入账 "+reply.value.optInt("credited")+" 分"
                            action.path == "/spin/release" -> "已发放 "+reply.value.optInt("released")+" 积分"
                            action.path == "/admin/matches" -> "本局实际入账 " + reply.value.optInt("earned") + " 积分；已生成免费转盘资格"
                            else -> "已完成：" + action.label
                        }
                        withContext(Dispatchers.IO) { store.finish(action, receipt) }
                        pending = null
                        notice = receipt
                        try { snapshot = ReadApi(address, credential).load() }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (_: SessionRequired) { session = ""; snapshot = null; error = "操作已确认成功；会话过期，请重新登录。" }
                        catch (_: Exception) { error = "操作已确认成功，但刷新失败；请刷新，不要重复提交。"; snapshot = null }
                    }
                    is ActionReply.Rejected -> {
                        val receipt = "服务器拒绝本次操作（HTTP ${reply.code}）。请刷新并检查余额、次数或权限。"
                        withContext(Dispatchers.IO) { store.finish(action, receipt) }
                        pending = null
                        error = receipt
                        snapshot = null
                    }
                    ActionReply.SessionExpired -> { session = ""; snapshot = null; error = "会话已失效。请重新登录后重试原请求。" }
                    ActionReply.Uncertain -> error = "结果暂未确认。请使用原请求编号重试，不要重新发起交易。"
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { error = "操作记录暂未确认，请重试原请求。" }
            finally { busy = false }
        }
    }
    fun refresh() {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                if(session.isBlank()) session = loginSession(base, token)
                val store = ActionStore(context, base, token)
                val (stored, receipt) = withContext(Dispatchers.IO) { store.read() to store.lastReceipt() }
                pending = stored
                if (receipt.isNotBlank()) notice = "最近回执：" + receipt
                snapshot = ReadApi(base, session).load()
            }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: SessionRequired) { session = ""; snapshot = null; error = "会话已失效，请重新登录。" }
            catch (_: Exception) { snapshot = null; error = "连接未成功，请检查 HTTPS 地址、登录码及服务器状态。" }
            finally { busy = false }
        }
    }
    fun disconnect() {
        if(busy) return
        val address=base
        val active=session
        busy=true
        scope.launch {
            try {
                val confirmed=active.isBlank() || logoutSession(address,active)
                error=if(confirmed) "" else "本机已退出，服务端会话撤销未确认；重新登录会使旧会话失效。"
            } finally {
                pending=null; confirmation=null; snapshot=null; token=""; session=""; tab=0; notice=""; busy=false
            }
        }
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(12.dp))
            Text("心愿乐园", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("原生安卓开发版 · RC14", color = MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.height(12.dp))
            if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.primary)
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            pending?.let { action ->
                Panel {
                    Text("待确认操作：" + action.label, fontWeight = FontWeight.Bold)
                    Text("仅使用原请求编号重试。")
                    Button(onClick = { execute(action) }, enabled = !busy && session.isNotBlank()) { Text("重试原请求") }
                    TextButton(onClick = { disconnect() }, enabled = !busy) { Text("退出登录（保留已保存的请求）") }
                }
            }
            confirmation?.let { action ->
                AlertDialog(onDismissRequest = { confirmation = null },
                    title = { Text("确认操作") }, text = { Text(action.label) },
                    confirmButton = { TextButton(onClick = { execute(action) }, enabled = !busy) { Text("确认") } },
                    dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } })
            }
            val canAct = !busy && pending == null && confirmation == null && session.isNotBlank()
            val data = snapshot
            if (data == null) {
                Panel {
                    Text("登录心愿乐园", fontWeight = FontWeight.Bold)
                    Text("使用各自的独立登录码。角色由服务端验证，登录码和会话凭据只保存在运行内存中。")
                    OutlinedTextField(base, { base = it; session = "" }, label = { Text("HTTPS API 地址") },
                        singleLine = true, enabled = !busy && pending == null, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(token, { token = it; session = "" }, label = { Text("角色登录码") },
                        singleLine = true, enabled = !busy && pending == null, visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth())
                    Button(onClick = { refresh() }, enabled = !busy && base.isNotBlank() && token.length >= 32,
                        modifier = Modifier.fillMaxWidth()) { Text(if (busy) "正在连接…" else if(session.isBlank()) "登录" else "重新读取") }
                }
                Spacer(Modifier.height(12.dp))
                Text("战绩采用手动录入，无需提交截图。真实交易以服务器确认结果为准。")
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (data.admin) "管理端 · 服务器权限" else "陪玩端 · 服务器权限",
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = { refresh() }, enabled = !busy) { Text("刷新") }
                    TextButton(onClick = { disconnect() }, enabled = !busy && pending == null) { Text("退出") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                val titles = listOf("首页","商城","心愿","背包","订单", if (data.admin) "战绩" else "抽奖","费用","计划","挑战","藏宝阁","消息","结算转盘")
                ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                    titles.forEachIndexed { i, title -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title) }) }
                }
                val unread=data.messages.optInt("unread")
                TextButton(onClick={tab=10},enabled=!busy) { Text(if(unread>0) "消息 · $unread 条未读" else "消息中心") }
                if(data.spin.optInt("pending")>0) TextButton(onClick={tab=11},enabled=!busy){Text("结算转盘 · "+data.spin.optInt("pending")+"次免费抽奖")}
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
                                    if (a.optInt("claimable") > 0 && !data.admin)
                                        Button(enabled = canAct, onClick = {
                                            propose("/progress/achievements/" + a.optString("code") + "/claim", JSONObject(), "领取成就：" + a.optString("title"))
                                        }) { Text("领取 " + a.optInt("claimable") + " 分") }
                                }
                            }
                        }
                        1 -> {
                            item { Text("全部商城奖励 · 价格及免费概率") }
                            items(prizes) { p -> Panel {
                                Text(p.optString("name"), fontWeight = FontWeight.Bold)
                                Text(p.optInt("points").toString() + " 积分")
                                Text("免费抽中概率 " + (p.optInt("free_ppm") / 10000.0) + "%")
                                if (!data.admin) {
                                    val reward = data.wallet.optInt("battle") + data.wallet.optInt("promo")
                                    val price = p.optInt("points")
                                    Button(enabled = canAct && reward >= price, onClick = {
                                        propose("/shop/exchange", JSONObject().put("prize_id",p.optString("id")).put("use_heart",false).put("expected_price",price).put("expected_heart",0), "兑换 " + p.optString("name") + "，消耗 " + price + " 奖励积分")
                                    }) { Text("奖励积分兑换") }
                                    if (reward < price) {
                                        val short=price-reward
                                        Text("还差 $short 奖励积分。")
                                        if(data.wallet.optInt("heart")>=short) {
                                            OutlinedButton(enabled=canAct,onClick={
                                                propose("/shop/exchange",JSONObject().put("prize_id",p.optString("id"))
                                                    .put("use_heart",true).put("expected_price",price).put("expected_heart",short),
                                                    "兑换 "+p.optString("name")+"：总价 $price 分，使用 $reward 奖励积分和 $short 心愿本金积分（¥"+(short/10)+"."+(short%10)+"）。余额变化需重新确认。")
                                            }){Text("自愿使用 $short 本金积分补足")}
                                        }
                                    }
                                }
                            } }
                        }
                        2 -> {
                            item { Text("心愿共用余额，兑换后其他进度同步减少。") }
                            if (!data.admin) item { WishEditor(prizes, canAct, ::propose) }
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
                            if (!data.admin) {
                                item { Text("道具商城", fontWeight = FontWeight.Bold) }
                                items(catalog.values.toList().filter { it.optBoolean("purchasable") }) { card ->
                                    Panel {
                                        Text(card.optString("name"))
                                        Text(card.optString("effect"))
                                        Button(enabled = canAct && data.wallet.optInt("battle") >= card.optInt("price"), onClick = {
                                            propose("/game/cards/buy",JSONObject().put("code",card.optInt("code")), "购买 " + card.optString("name") + "，消耗 " + card.optInt("price") + " 战绩积分")
                                        }) { Text("购买 " + card.optInt("price") + " 分") }
                                    }
                                }
                            }
                        }
                        4 -> {
                            val names = prizes.associate { it.optString("id") to it.optString("name") }
                            item { Text("奖励兑换与中奖订单") }
                            items(data.orders.objects()) { order -> Panel {
                                Text(names[order.optString("prize")] ?: "奖励", fontWeight = FontWeight.Bold)
                                Text(order.optInt("points").toString() + " 积分 · " + order.optString("state"))
                                val id = order.optString("id")
                                if (order.optString("state") == "pending" && data.admin)
                                    Button(enabled = canAct,onClick = { propose("/admin/orders/$id/fulfill",JSONObject(),"确认已实际兑现该奖励") }) { Text("确认兑现") }
                                if (order.optString("state") == "pending" && !data.admin && order.optString("source") == "exchange")
                                    OutlinedButton(enabled = canAct,onClick = { propose("/orders/$id/cancel",JSONObject(),"取消未兑现订单并原路退积分") }) { Text("取消订单") }
                            } }
                        }
                        5 -> {
                            if (data.admin) item { MatchEditor(data.plans,canAct, ::propose) }
                            else {
                                item { DrawEditor(prizes, data.wallet, canAct, ::propose) }
                                items(data.draws.objects()) { draw ->
                                    Panel {
                                        Text(draw.optString("kind") + " · " + draw.optString("state"))
                                        val prize = prizes.firstOrNull { it.optString("id") == draw.optString("prize") }
                                        Text(prize?.optString("name") ?: "未抽中奖励")
                                        if (draw.optString("state") == "offer") {
                                            val id = draw.optString("id")
                                            Button(enabled = canAct && data.wallet.optInt("battle") >= 20, onClick = {
                                                propose("/draw/$id/resolve",JSONObject().put("accept",true),"自愿兑换已抽中的奖励，消耗20战绩积分")
                                            }) { Text("20积分兑换") }
                                            OutlinedButton(enabled = canAct, onClick = {
                                                propose("/draw/$id/resolve",JSONObject().put("accept",false),"放弃本次兑换机会，不扣积分")
                                            }) { Text("免费放弃") }
                                        }
                                    }
                                }
                            }
                        }
                        6 -> {
                            item { FeeIntro(data.admin,data.wallet.optInt("heart"),canAct,::propose) }
                            item { Text("陪玩费记录",fontWeight=FontWeight.Bold) }
                            items(data.fees.objects(),key={"fee-"+it.optString("id")}) { fee ->
                                FeeRecord(fee,data.admin,canAct,::propose)
                            }
                            item { Text("退款记录",fontWeight=FontWeight.Bold) }
                            items(data.refunds.objects(),key={"refund-"+it.optString("id")}) { refund ->
                                RefundRecord(refund,data.admin,canAct,::propose)
                            }
                        }
                        7 -> {
                            item { GamePlanEditor(data.admin,data.cards,data.plans,data.rules,canAct,::propose) }
                            items(data.plans.objects(),key={"plan-"+it.optString("match_id")}) { plan ->
                                GamePlanRecord(plan,canAct,::propose)
                            }
                        }
                        8 -> {
                            if(data.admin) item { ChallengeEditor(data.latestMatch,data.rules,canAct,::propose) }
                            item { Text("趣味挑战记录",fontWeight=FontWeight.Bold) }
                            if(data.offers.length()==0) item { Text("暂无挑战") }
                            items(data.offers.objects(),key={"offer-"+it.optString("match_id")}) { offer ->
                                ChallengeRecord(offer,data.rules,data.admin,canAct,::propose)
                            }
                        }
                        9 -> {
                            val hasOpenPlan=data.plans.objects().any { it.optString("state")=="open" }
                            item { Text("虚拟藏宝阁 · 自愿收藏",fontWeight=FontWeight.Bold) }
                            if(data.vault.length()==0) item { Text("暂无虚拟收藏凭证") }
                            items(data.vault.objects(),key={"vault-"+it.optString("id")}) { entry ->
                                VaultRecord(entry,data.admin,hasOpenPlan,canAct,::propose)
                            }
                        }
                        10 -> {
                            val latest=data.messages.optLong("latest_id")
                            val records=data.messages.optJSONArray("items").objects()
                            item {
                                Panel {
                                    Text("消息中心",fontWeight=FontWeight.Bold)
                                    Text("未读 ${data.messages.optInt("unread")} 条 · 最近100条业务通知")
                                    Button(enabled=canAct&&latest>0&&data.messages.optInt("unread")>0,onClick={
                                        propose("/messages/read",JSONObject().put("through",latest),"将当前已收到的消息全部标记为已读。")
                                    }){Text("全部已读")}
                                    Text("点击顶部刷新获取新消息。当前版本仅支持应用内通知。")
                                }
                            }
                            if(records.isEmpty()) item { Text("暂无消息") }
                            items(records,key={"message-"+it.optLong("id")}) { row ->
                                Panel {
                                    Text((if(row.optBoolean("read")) "" else "未读 · ")+row.optString("title"),fontWeight=FontWeight.Bold)
                                    Text(row.optString("created"),style=MaterialTheme.typography.bodySmall)
                                    val section=row.optString("section")
                                    val target=when(section) {
                                        "费用"->6;"订单"->4;"计划"->7;"挑战"->8;"藏宝阁"->9
                                        "战绩"->if(data.admin)5 else 0
                                        else->0
                                    }
                                    TextButton(enabled=!busy,onClick={tab=target}){Text("查看"+section)}
                                }
                            }
                        }
                        11 -> {
                            item { SettlementSpinHeader(data.spin,data.admin,canAct,::propose) }
                            val results=data.spin.optJSONArray("history").objects()
                            if(results.isEmpty()) item { Text("暂无结算转盘记录") }
                            items(results,key={"spin-"+it.optString("match_id")}) { record ->
                                SpinRecord(record,data.admin,canAct,::propose)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}
