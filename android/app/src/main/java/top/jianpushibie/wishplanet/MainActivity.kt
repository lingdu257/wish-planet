package top.jianpushibie.wishplanet

import android.os.Bundle
import android.content.res.Configuration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import kotlin.math.roundToInt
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
    val ledger: JSONArray,
    val budgetLedger: JSONArray,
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
    val spin: JSONObject,
    val accounts: JSONArray,
    val wheelChoices: JSONObject,
    val growth: JSONObject,
    val adminAudit: JSONObject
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
        val wallet=JSONObject(get("/wallet"))
        coroutineScope {
            val gate=Semaphore(6)
            suspend fun <T> request(block:()->T):T=gate.withPermit(block)
            val ledger=async { request { JSONArray(get("/ledger")) } }
            val budgetLedger=async { if(wallet.has("budget")) request { JSONArray(get("/admin/budget-ledger")) } else JSONArray() }
            val rules=async { request { JSONObject(get("/rules")) } }
            val progress=async { request { JSONObject(get("/progress")) } }
            val orders=async { request { JSONArray(get("/orders")) } }
            val cards=async { request { JSONObject(get("/game/cards")) } }
            val draws=async { request { JSONArray(get("/draws")) } }
            val fees=async { request { JSONArray(get("/fees")) } }
            val refunds=async { request { JSONArray(get("/refunds")) } }
            val plans=async { request { JSONArray(get("/game/plans")) } }
            val latestMatch=async { request { JSONObject(get("/game/latest-match")) } }
            val offers=async { request { JSONArray(get("/game/offers")) } }
            val vault=async { request { JSONArray(get("/game/vault")) } }
            val messages=async { request { JSONObject(get("/messages")) } }
            val spin=async { request { JSONObject(get("/spin")) } }
            val accounts=async { if(wallet.has("budget")) request { JSONArray(get("/admin/accounts")) } else JSONArray() }
            val wheelChoices=async { request { JSONObject(get("/wheel/recommendations")) } }
            val growth=async { request { JSONObject(get("/growth/events?limit=100")) } }
            val adminAudit=async { if(wallet.has("budget")) request { JSONObject(get("/admin/audit?limit=100")) } else JSONObject() }
            Snapshot(wallet,ledger.await(),budgetLedger.await(),rules.await(),progress.await(),orders.await(),
                cards.await(),draws.await(),fees.await(),refunds.await(),plans.await(),latestMatch.await(),
                offers.await(),vault.await(),messages.await(),spin.await(),accounts.await(),wheelChoices.await(),
                growth.await(),adminAudit.await())
        }
    }
}


private fun demoObject(vararg fields:Pair<String,Any?>):JSONObject =
    JSONObject().apply { fields.forEach { put(it.first,it.second) } }

private fun demoArray(values:Iterable<Any?>):JSONArray =
    JSONArray().apply { values.forEach { put(it) } }

private fun demoSnapshot(admin:Boolean):Snapshot {
    val prizes=listOf(
        demoObject("id" to "G06","name" to "暖心小礼物","points" to 188,"free_ppm" to 1200),
        demoObject("id" to "G08","name" to "奶茶约会券","points" to 288,"free_ppm" to 900),
        demoObject("id" to "G12","name" to "星光纪念礼","points" to 500,"free_ppm" to 500),
        demoObject("id" to "G16","name" to "周末惊喜礼盒","points" to 680,"free_ppm" to 300),
        demoObject("id" to "G21","name" to "专属纪念礼","points" to 888,"free_ppm" to 150),
        demoObject("id" to "G27","name" to "梦幻心愿礼","points" to 1288,"free_ppm" to 80)
    )
    val contracts=(1..6).map { i -> demoObject("kills" to (i*2+2),"rank" to (7-i).coerceAtLeast(1),"bonus" to (i*20)) }
    val penalties=listOf(
        listOf("分享一件开心的小事","说出一个兴趣爱好","选择一首喜欢的歌"),
        listOf("分享最近一次旅行","说出一个小愿望","描述理想的周末","推荐一部喜欢的剧"),
        listOf("分享一次难忘经历","说出最看重的品质","讲一个童年故事","选择一次想体验的活动"),
        listOf("共同制定一个小目标","分享一个未来计划","说出最喜欢的相处方式","互相推荐一本书")
    )
    val rules=demoObject(
        "prizes" to demoArray(prizes),
        "contracts" to demoArray(contracts),
        "penalties" to demoArray(penalties.map { demoArray(it) })
    )
    val achievements=demoArray(listOf(
        demoObject("code" to "kills100","title" to "百人淘汰","progress" to 82,"target" to 100,"claimable" to 0),
        demoObject("code" to "matches20","title" to "并肩作战","progress" to 24,"target" to 20,"claimable" to 10),
        demoObject("code" to "rescues10","title" to "及时救援","progress" to 7,"target" to 10,"claimable" to 0),
        demoObject("code" to "wins5","title" to "胜利同行","progress" to 6,"target" to 5,"claimable" to 15)
    ))
    val wishes=demoArray(listOf(
        demoObject("slot" to "short","prize_id" to "G06","prize" to demoObject("name" to "暖心小礼物"),"progress" to 67,"badges" to demoArray(listOf(25,50))),
        demoObject("slot" to "medium","prize_id" to "G12","prize" to demoObject("name" to "星光纪念礼"),"progress" to 32,"badges" to demoArray(listOf(25))),
        demoObject("slot" to "long","prize_id" to "G27","prize" to demoObject("name" to "梦幻心愿礼"),"progress" to 12,"badges" to demoArray(emptyList<Int>()))
    ))
    val collection=demoArray(listOf(
        demoObject("id" to "G06","name" to "暖心小礼物","lit" to true),
        demoObject("id" to "G08","name" to "奶茶约会券","lit" to true),
        demoObject("id" to "G12","name" to "星光纪念礼","lit" to false),
        demoObject("id" to "G16","name" to "周末惊喜礼盒","lit" to false)
    ))
    val progress=demoObject(
        "honor" to demoObject("level" to 5,"name" to "钻石女战神","next" to 2000),
        "stats" to demoObject("matches" to 28,"kills" to 186,"wins" to 7,"lifetime" to 1480),
        "achievements" to achievements,"wishes" to wishes,"collection" to collection
    )
    val catalog=(1..23).map { code ->
        demoObject("code" to code,"name" to when(code){1->"勇气徽章";2->"幸运星";3->"守护之盾";15->"任务宝箱";else->"基础道具$code"},
            "effect" to "用于下一局自愿计划，实际效果以服务器规则为准。",
            "purchasable" to (code in 1..4),"price" to 80+code*10,
            "availability" to if(code in 1..4) "shop" else "drop_only")
    }
    val rareCatalog=(24..31).map { code ->
        demoObject("code" to code,"name" to when(code){24->"星耀守护卡";26->"双重契约卡";30->"梦幻宝箱";else->"稀有道具$code"},
            "rarity" to "稀有","effect" to "免费里程碑道具，按服务端规则使用。",
            "availability" to "milestone_only","played" to 18,"required_matches" to 20,"claimed" to (code==24),"claimable" to (code==26))
    }
    val inventory=demoArray(listOf(
        demoObject("id" to "demo-card-0001","code" to 1,"state" to "owned"),
        demoObject("id" to "demo-card-0015","code" to 15,"state" to "owned","task_kills" to 8,"task_rank" to 3,"task_reward" to 120),
        demoObject("id" to "demo-card-0030","code" to 30,"state" to "owned")
    ))
    val cards=demoObject("catalog" to demoArray(catalog),"rare_catalog" to demoArray(rareCatalog),
        "inventory" to inventory,"reward_tasks" to demoArray(emptyList<Any?>()))
    val wheelCategories=listOf(
        demoObject("kind" to "gift","options" to demoArray(listOf(demoObject("value" to "G06","label" to "暖心小礼物"),demoObject("value" to "G08","label" to "奶茶约会券"))),
            "preset" to demoObject("value" to "G08","label" to "奶茶约会券"),"preset_invalid" to false,
            "latest" to demoObject("value" to "G06","label" to "暖心小礼物","mode" to "random")),
        demoObject("kind" to "contract","options" to demoArray(listOf(demoObject("value" to "1","label" to "一级契约"),demoObject("value" to "2","label" to "二级契约"))),
            "preset" to JSONObject.NULL,"preset_invalid" to false,"latest" to JSONObject.NULL),
        demoObject("kind" to "card","options" to demoArray(listOf(demoObject("value" to "demo-card-0001","label" to "勇气徽章"),demoObject("value" to "demo-card-0015","label" to "任务宝箱"))),
            "preset" to JSONObject.NULL,"preset_invalid" to false,"latest" to JSONObject.NULL),
        demoObject("kind" to "vault","options" to demoArray(listOf(demoObject("value" to "demo-vault-0001","label" to "星月藏宝凭证"))),
            "preset" to JSONObject.NULL,"preset_invalid" to false,"latest" to JSONObject.NULL),
        demoObject("kind" to "challenge","options" to demoArray(listOf(demoObject("value" to "0","label" to "日常互动"),demoObject("value" to "1","label" to "兴趣分享"))),
            "preset" to JSONObject.NULL,"preset_invalid" to false,"latest" to JSONObject.NULL)
    )
    val wheelChoices=demoObject("categories" to demoArray(wheelCategories))
    val wallet=demoObject("battle" to 1280,"promo" to 460,"heart" to 120)
    if(admin) wallet.put("budget",20000)
    val ledger=demoArray(listOf(
        demoObject("id" to "demo-ledger-01","kind" to "match","battle" to 80,"promo" to 0,"heart" to 0,"day" to "2026-12-14","week" to "2026-W50","ref" to "demo-match-0001"),
        demoObject("id" to "demo-ledger-02","kind" to "achievement","battle" to 0,"promo" to 10,"heart" to 0,"day" to "2026-12-14","week" to "2026-W50","ref" to "matches20"),
        demoObject("id" to "demo-ledger-03","kind" to "spin_reward","battle" to 0,"promo" to 5,"heart" to 0,"day" to "2026-12-15","week" to "2026-W51","ref" to "demo-spin-01")
    ))
    val budgetLedger=demoArray(listOf(
        demoObject("id" to "demo-budget-01","amount" to 20000,"kind" to "initial_funding","day" to "2026-12-01"),
        demoObject("id" to "demo-budget-02","amount" to 5000,"kind" to "fund","day" to "2026-12-10")
    ))
    val orders=demoArray(listOf(demoObject("id" to "demo-order-0001","prize" to "G06","points" to 188,"state" to "pending","source" to "exchange")))
    val draws=demoArray(listOf(demoObject("id" to "demo-draw-0001","kind" to "free","state" to "offer","prize" to "G08")))
    val fees=demoArray(listOf(demoObject("id" to "demo-fee-0001","cents" to 9900,"selected" to 200,"state" to "settled","remaining" to 120,"bonus" to 100,"released" to 40)))
    val refunds=demoArray(listOf(demoObject("id" to "demo-refund-0001","state" to "pending","points" to 50)))
    val plans=demoArray(listOf(demoObject("match_id" to "demo-match-0001","state" to "settled","tier" to 2,"extra_tier" to 0,"challenge_task" to 1)))
    val latestMatch=demoObject("can_offer" to true,"match" to demoObject("id" to "demo-match-0002","kills" to 8,"rank" to 3))
    val offers=demoArray(listOf(demoObject("match_id" to "demo-match-0002","level" to 2,"task" to 4,"state" to "offered")))
    val vault=demoArray(listOf(demoObject("id" to "demo-vault-0001","level" to "R","title" to "星月藏宝凭证","state" to "open")))
    val messages=demoObject("unread" to 2,"latest_id" to 3,"items" to demoArray(listOf(
        demoObject("id" to 1,"title" to "本周战绩已结算","created" to "2026-12-14 20:30","read" to false,"section" to "战绩"),
        demoObject("id" to 2,"title" to "心愿礼物已更新","created" to "2026-12-14 19:10","read" to false,"section" to "订单"),
        demoObject("id" to 3,"title" to "新的趣味挑战邀请","created" to "2026-12-14 18:05","read" to true,"section" to "挑战")
    )))
    val spin=demoObject("pending" to 1,"deferred_points" to 5,"next_designated_question" to 11,
        "history" to demoArray(listOf(
            demoObject("match_id" to "demo-spin-0001","kind" to "truth","state" to "revealed","asker" to "admin","question" to 11,"suggestion" to 12,"mode" to "random","reversal_state" to ""),
            demoObject("match_id" to "demo-spin-0002","kind" to "points","state" to "credited","points" to 5,"credited" to 5)
        )))
    val accounts=if(admin) demoArray(listOf(
        demoObject("phone" to "138****0001","nickname" to "示例陪玩","state" to "active","created" to "2026-12-01"),
        demoObject("phone" to "139****0002","nickname" to "待关联用户","state" to "pending","created" to "2026-12-14")
    )) else demoArray(emptyList<Any?>())
    val growth=demoObject("events" to demoArray(listOf(
        demoObject("id" to 1,"event_type" to "match_settled","created_at" to "2026-12-14T12:30:00Z","payload" to demoObject("kills" to 8,"rank" to 3,"earned" to 80)),
        demoObject("id" to 2,"event_type" to "honor_level_up","created_at" to "2026-12-13T12:30:00Z","payload" to demoObject("level" to 5,"title" to "钻石女战神")),
        demoObject("id" to 3,"event_type" to "prize_won","created_at" to "2026-12-12T12:30:00Z","payload" to demoObject("prize_id" to "G08")),
        demoObject("id" to 4,"event_type" to "truth_round_completed","created_at" to "2026-12-11T12:30:00Z","payload" to demoObject("kind" to "truth"))
    )))
    val adminAudit=if(admin) demoObject("events" to demoArray(listOf(
        demoObject("id" to "demo-audit-01","action" to "wheel_preset","target" to "gift","created" to "2026-12-14T10:00:00Z",
            "request" to demoObject("kind" to "gift","value" to "G08"),"result" to demoObject("state" to "saved")),
        demoObject("id" to "demo-audit-02","action" to "account_activate","target" to "138****0001","created" to "2026-12-13T10:00:00Z",
            "request" to demoObject(),"result" to demoObject("state" to "active"))
    ))) else demoObject("events" to demoArray(emptyList<Any?>()))
    return Snapshot(wallet,ledger,budgetLedger,rules,progress,orders,cards,draws,fees,refunds,plans,latestMatch,
        offers,vault,messages,spin,accounts,wheelChoices,growth,adminAudit)
}

@Composable
private fun WishPlanet() {
    val base = API_ROOT
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var token by remember { mutableStateOf("") } // administrator bootstrap only
    var phone by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var adminMode by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf<LocalAccount?>(null) }
    var waitingPair by remember { mutableStateOf(false) }
    var initialized by remember { mutableStateOf(false) }
    var vaultError by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf("") }
    var snapshot by remember { mutableStateOf<Snapshot?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    val reviewPreview = context.packageName.endsWith(".review")
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var previewAdmin by rememberSaveable { mutableStateOf(true) }
    val accountVault=remember(context){AccountVault(context)}
    var pending by remember { mutableStateOf<PendingAction?>(null) }
    var confirmation by remember { mutableStateOf<PendingAction?>(null) }
    var notice by remember { mutableStateOf("") }
    var wheelResult by remember { mutableStateOf<WheelOutcome?>(null) }
    fun propose(path: String, body: JSONObject, label: String) {
        if (reviewPreview) { error = "只读预览：业务操作不可提交。"; return }
        if (!busy && pending == null && confirmation == null && wheelResult == null)
            confirmation = PendingAction(path, body.toString(), label)
    }
    fun execute(action: PendingAction) {
        if (reviewPreview) { error = "只读预览：业务操作不可提交。"; return }
        if (busy || (pending != null && pending != action)) return
        val address = base
        if (session.isBlank()) { error = "请先重新登录，原请求仍保留。"; return }
        val credential = session
        val loginCode = account?.identity ?: return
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
                            action.path == "/spin/claim" && reply.value.optString("kind") == "truth" -> "抽中真心话：" + (if(reply.value.optString("asker")=="admin") "老板提问" else "陪玩提问")
                            action.path == "/spin/claim" -> "抽中 "+reply.value.optInt("points")+" 积分；本次记录已入账 "+reply.value.optInt("credited")+" 分"
                            action.path.startsWith("/spin/") && action.path.endsWith("/topic") -> "选题完成"
                            action.path == "/spin/release" -> "已发放 "+reply.value.optInt("released")+" 积分"
                            action.path == "/admin/matches" -> "本局实际入账 " + reply.value.optInt("earned") + " 积分；已生成免费转盘资格"
                            else -> "已完成：" + action.label
                        }
                        withContext(Dispatchers.IO) { store.finish(action, receipt) }
                        pending = null
                        notice = receipt
                        wheelResult=outcomeFor(action.path,JSONObject(action.body),reply.value,snapshot?.rules)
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
        if (reviewPreview) {
            snapshot=demoSnapshot(previewAdmin); tab=0; error=""; notice="预览数据已重置。"; return
        }
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                var local=account
                if(local==null) {
                    local=if(adminMode) {
                        require(token.length>=32)
                        LocalAccount("","",token.trim(),admin=true)
                    } else {
                        require(validPhone(phone)&&nickname.trim().length in 1..24)
                        LocalAccount(normalizePhone(phone),nickname.trim(),newDeviceSecret())
                    }
                    val created=local!!
                    withContext(Dispatchers.IO){accountVault.save(created)}
                    account=created
                    token=""
                }
                val identity=local!!
                if(session.isBlank()) {
                    if(identity.admin) {
                        val reply=sendAction(base,identity.secret,PendingAction("/auth/login","{}","管理员登录"))
                        if(reply !is ActionReply.Success || reply.value.optString("role")!="admin") error("管理员身份未确认")
                        session=reply.value.getString("token")
                    } else {
                        val body=JSONObject().put("phone",identity.phone)
                        val path=if(identity.enrolled) "/auth/device-login" else "/auth/register"
                        if(!identity.enrolled) body.put("nickname",identity.nickname)
                        val reply=sendAction(base,identity.secret,PendingAction(path,body.toString(),"手机号注册或登录"))
                        if(reply !is ActionReply.Success) error("账户未确认")
                        val status=reply.value.optString("state")
                        require(status in listOf("pending","active"))
                        val saved=identity.copy(enrolled=true,auto=true)
                        withContext(Dispatchers.IO){accountVault.save(saved)}
                        account=saved
                        waitingPair=status=="pending"
                        if(waitingPair){snapshot=null;notice="注册成功，等待管理员首次关联。";return@launch}
                        require(reply.value.optString("role")=="player")
                        session=reply.value.getString("token")
                    }
                    require(session.startsWith("wp_")&&session.length>=40)
                }
                val active=identity.copy(enrolled=true,auto=true)
                withContext(Dispatchers.IO){accountVault.save(active)}
                account=active
                waitingPair=false
                val store = ActionStore(context, base, active.identity)
                val (stored, receipt) = withContext(Dispatchers.IO) { store.read() to store.lastReceipt() }
                pending = stored
                if (receipt.isNotBlank()) notice = "最近回执：" + receipt
                snapshot = ReadApi(base, session).load()
            }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: SessionRequired) { session = ""; snapshot = null; error = "会话已失效，请重新登录。" }
            catch (_: Exception) { snapshot = null; error = "暂未连接成功，请检查网络或联系管理员。原注册凭据保留，可重试。" }
            finally { busy = false }
        }
    }
    fun disconnect() {
        if(reviewPreview) { snapshot=demoSnapshot(previewAdmin); tab=0; return }
        if(busy) return
        val address=base
        val active=session
        busy=true
        scope.launch {
            try {
                val confirmed=active.isBlank() || logoutSession(address,active)
                error=if(confirmed) "" else "本机已退出，服务端会话撤销未确认；重新登录会使旧会话失效。"
            } finally {
                pending=null; confirmation=null; wheelResult=null; snapshot=null; token=""; session=""; tab=0; notice=""; waitingPair=false
                try {
                    account?.let { old ->
                        if(old.admin){withContext(Dispatchers.IO){accountVault.clearAdmin()};account=null;adminMode=false}
                        else {val paused=old.copy(auto=false);withContext(Dispatchers.IO){accountVault.save(paused)};account=paused}
                    }
                } catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(_:Exception){vaultError=true;error="本机登录记录处理失败，请联系管理员。"}
                finally{busy=false}
            }
        }
    }
    LaunchedEffect(Unit) {
        if(reviewPreview) {
            snapshot=demoSnapshot(previewAdmin)
            initialized=true
            notice="内部审核预览 · 示例数据 · 不连接服务器 · 业务提交已禁用"
            return@LaunchedEffect
        }
        try {
            val saved=withContext(Dispatchers.IO){accountVault.read()}
            account=saved
            if(saved!=null){adminMode=saved.admin;phone=saved.phone;nickname=saved.nickname}
            initialized=true
            if(saved?.auto==true)refresh()
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){vaultError=true;initialized=true;error="无法读取本机安全登录记录，请联系管理员；不会自动覆盖原凭据。"}
    }
    var headerHeightPx by remember { mutableIntStateOf(0) }
    var headerOffsetPx by remember { mutableFloatStateOf(0f) }
    val headerScrollConnection = remember(headerHeightPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val height = headerHeightPx.toFloat()
                if (available.y >= 0f || height <= 0f) return Offset.Zero
                val previous = headerOffsetPx
                val next = (previous + available.y).coerceIn(-height, 0f)
                headerOffsetPx = next
                return Offset(0f, next - previous)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val height = headerHeightPx.toFloat()
                if (available.y <= 0f || height <= 0f) return Offset.Zero
                val previous = headerOffsetPx
                val next = (previous + available.y).coerceIn(-height, 0f)
                headerOffsetPx = next
                return Offset(0f, next - previous)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val height = headerHeightPx.toFloat()
                val current = headerOffsetPx
                if (height > 0f && current < 0f && current > -height) {
                    val target = if (current <= -height * 0.45f) -height else 0f
                    Animatable(current).animateTo(
                        target,
                        spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
                    ) { headerOffsetPx = value.coerceIn(-height, 0f) }
                }
                return Velocity.Zero
            }
        }
    }
    LaunchedEffect(isImeVisible, isLandscape) { headerOffsetPx = 0f }
    LaunchedEffect(headerHeightPx) {
        headerOffsetPx = headerOffsetPx.coerceIn(-headerHeightPx.toFloat(), 0f)
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize()
                .nestedScroll(headerScrollConnection)
                .safeDrawingPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            val data = snapshot
            val canAct = !busy && pending == null && confirmation == null && wheelResult == null &&
                (reviewPreview || session.isNotBlank())
            val titles = data?.let { d ->
                listOf("首页","商城","心愿","背包","订单", if (d.admin) "战绩" else "抽奖","费用","计划","挑战","藏宝阁","消息","结算转盘","玩法转盘","积分流水","成长空间") +
                    if (d.admin) listOf("管理中心") else emptyList()
            }
            val unread = data?.messages?.optInt("unread") ?: 0
            Box(
                Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
                    val header = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                    if (headerHeightPx != header.height) headerHeightPx = header.height
                    val offset = headerOffsetPx.roundToInt().coerceIn(-header.height, 0)
                    layout(header.width, (header.height + offset).coerceIn(constraints.minHeight, constraints.maxHeight)) {
                        header.placeRelative(0, offset)
                    }
                }
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(if (isImeVisible) 2.dp else if (isLandscape) 4.dp else 10.dp))
                    if (isImeVisible) {
                        Text(
                            if (reviewPreview) "心愿乐园 · 只读预览" else "心愿乐园",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold
                        )
                    } else if (reviewPreview) {
                        Text("心愿乐园", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    } else if (isLandscape) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("心愿乐园", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(
                                if (reviewPreview) "内部审核版 · RC16-review" else "原生安卓开发版 · RC16",
                                color = MaterialTheme.colorScheme.secondary,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else {
                        Text("心愿乐园", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text(
                            if (reviewPreview) "内部审核版 · RC16-review" else "原生安卓开发版 · RC16",
                            color = MaterialTheme.colorScheme.secondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Spacer(Modifier.height(if (isImeVisible) 2.dp else 8.dp))
                    if (reviewPreview && !isImeVisible) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(50.dp)
                            ) {
                                Text(
                                    "只读预览",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            Text(
                                "示例数据 · 不连接服务器",
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            TextButton(
                                onClick = { previewAdmin = !previewAdmin; snapshot = demoSnapshot(previewAdmin); tab = 0 },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(if (previewAdmin) "切换陪玩端" else "切换管理端")
                            }
                        }
                    }
                    if (notice.isNotBlank() && !isImeVisible &&
                        !(reviewPreview && notice.startsWith("内部审核预览"))
                    ) {
                        Text(notice, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                    if (error.isNotBlank()) {
                        Text(
                            if (reviewPreview && error.contains("只读")) "只读预览：业务操作不可提交。" else error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    pending?.let { action ->
                        Panel {
                            Text("待确认操作：" + action.label, fontWeight = FontWeight.Bold)
                            Text("仅使用原请求编号重试。")
                            Button(onClick = { execute(action) }, enabled = !busy && session.isNotBlank()) { Text("重试原请求") }
                            TextButton(onClick = { disconnect() }, enabled = !busy) { Text("退出登录（保留已保存的请求）") }
                        }
                    }
                    if (data != null) {
                        if (isImeVisible) {
                            Text(
                                if (reviewPreview) (if (data.admin) "管理端 · 只读预览" else "陪玩端 · 只读预览")
                                else if (data.admin) "管理端" else "陪玩端",
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (reviewPreview) (if (data.admin) "管理端" else "陪玩端")
                                    else if (data.admin) "管理端 · 服务器权限" else "陪玩端 · 服务器权限",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(
                                    onClick = { refresh() },
                                    enabled = !busy,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) { Text("刷新") }
                                TextButton(
                                    onClick = { disconnect() },
                                    enabled = !busy && pending == null,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) { Text(if (reviewPreview) "重置预览" else "退出") }
                            }
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (!isLandscape && !isImeVisible) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { tab = 10 },
                                    enabled = !busy,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        if (unread > 0) "消息 · $unread 条未读" else "消息中心",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1
                                    )
                                }
                                if (data.spin.optInt("pending") > 0) {
                                    TextButton(
                                        onClick = { tab = 11 },
                                        enabled = !busy,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            "结算转盘 · " + data.spin.optInt("pending") + "次免费抽奖",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            confirmation?.let { action ->
                AlertDialog(
                    onDismissRequest = { confirmation = null },
                    title = { Text("确认操作") },
                    text = { Text(action.label) },
                    confirmButton = { TextButton(onClick = { execute(action) }, enabled = !busy) { Text("确认") } },
                    dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } }
                )
            }
            wheelResult?.let { outcome -> WheelResultDialog(outcome) { wheelResult = null } }
            if (data == null) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Panel {
                        Text(if (adminMode) "管理员入口" else "欢迎来到心愿乐园",
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        val saved = account
                        if (saved != null) {
                            Text(if (saved.admin) "管理员安全登录" else saved.nickname)
                            if (!saved.admin) Text("账号：" + saved.phone)
                            if (waitingPair) Text("注册成功 · 等待管理员首次关联")
                            else Text("已保存本机安全凭据，无需重复输入。")
                        } else if (adminMode) {
                            Text("管理员首次使用专属凭据，之后本机自动登录。")
                            OutlinedTextField(token, { token = it; submitted = false },
                                label = { Text("管理员凭据") }, singleLine = true,
                                isError = submitted && token.trim().length < 32,
                                supportingText = {
                                    Text(if (submitted && token.trim().length < 32)
                                        "请输入服务器部署后生成的管理员凭据（至少32字符）" else "首次设置后自动登录")
                                },
                                enabled = initialized && !busy && !vaultError,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth())
                        } else {
                            Text("只填手机号和昵称，不发送短信。")
                            OutlinedTextField(phone, { phone = it.take(32); submitted = false },
                                label = { Text("手机号") }, singleLine = true,
                                isError = (phone.isNotBlank() || submitted) && !validPhone(phone),
                                supportingText = {
                                    Text(if ((phone.isNotBlank() || submitted) && !validPhone(phone))
                                        "格式不正确：中国大陆手机号11位，其他地区请带国际区号" else "无需短信验证码")
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                enabled = initialized && !busy && !vaultError,
                                modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(nickname, { nickname = it.take(24); submitted = false },
                                label = { Text("昵称") }, singleLine = true,
                                isError = submitted && nickname.trim().isEmpty(),
                                supportingText = {
                                    Text(if (submitted && nickname.trim().isEmpty()) "请输入昵称" else "最多24个字符")
                                },
                                enabled = initialized && !busy && !vaultError,
                                modifier = Modifier.fillMaxWidth())
                            Text("手机号与昵称仅用于账号识别和管理员关联，不向其他用户公开。手机号未经短信验证；首次关联后自动登录。",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        val ready = saved != null ||
                            (if (adminMode) token.trim().length >= 32 else validPhone(phone) && nickname.trim().isNotEmpty())
                        Button(
                            onClick = {
                                submitted = true
                                if (ready) refresh()
                                else error = if (adminMode) "请输入管理员凭据。"
                                else if (!validPhone(phone)) "手机号格式不正确，请检查号码或国际区号。"
                                else "请输入昵称。"
                            },
                            enabled = initialized && !vaultError && !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (busy) "正在连接…" else if (waitingPair) "检查关联状态"
                                else if (saved != null || adminMode) "登录" else "注册并登录")
                        }
                        if (saved == null) {
                            TextButton(
                                enabled = initialized && !busy && !vaultError,
                                onClick = { adminMode = !adminMode; token = "" }
                            ) { Text(if (adminMode) "返回普通注册" else "管理员入口") }
                        } else if (saved.admin) {
                            TextButton(enabled = !busy, onClick = { disconnect() }) {
                                Text("清除本机管理员登录并重新设置")
                            }
                        }
                        if (!adminMode) Text("换手机或清除应用数据后需联系管理员恢复账户。",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("战绩采用手动录入，无需提交截图。真实交易以服务器确认结果为准。")
                    Spacer(Modifier.height(12.dp))
                }
            } else {
                if (!isImeVisible) {
                    ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                        titles.orEmpty().forEachIndexed { i, title ->
                            Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title) })
                        }
                    }
                }
                Spacer(Modifier.height(if (isImeVisible || isLandscape) 2.dp else 4.dp))
                val prizes = remember(data.rules) { data.rules.optJSONArray("prizes").objects() }
                val prizeNames = remember(prizes) { prizes.associate { it.optString("id") to it.optString("name") } }
                val prizeById = remember(prizes) { prizes.associateBy { it.optString("id") } }
                val inventory = remember(data.cards) { data.cards.optJSONArray("inventory").objects() }
                val ownedCoupons = remember(inventory) {
                    inventory.filter { it.optInt("code") in listOf(14,29,31) && it.optString("state")=="owned" }
                        .distinctBy { it.optInt("code") }
                }
                val catalogRows = remember(data.cards) {
                    data.cards.optJSONArray("catalog").objects().sortedBy { it.optInt("code") }
                }
                val rareCatalogRows = remember(data.cards) {
                    data.cards.optJSONArray("rare_catalog").objects().sortedBy { it.optInt("code") }
                }
                val catalog = remember(catalogRows) { catalogRows.associateBy { it.optInt("code") } }
                val rareCatalog = remember(rareCatalogRows) { rareCatalogRows.associateBy { it.optInt("code") } }
                val planRows = remember(data.plans) { data.plans.objects() }
                val hasOpenPlanCached = remember(planRows) { planRows.any { it.optString("state")=="open" } }
                AnimatedContent(
                    targetState = tab,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        val motion = spring<IntOffset>(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
                        if (targetState >= initialState) {
                            slideInHorizontally(initialOffsetX = { it / 12 }, animationSpec = motion) togetherWith
                                slideOutHorizontally(targetOffsetX = { -it / 12 }, animationSpec = motion)
                        } else {
                            slideInHorizontally(initialOffsetX = { -it / 12 }, animationSpec = motion) togetherWith
                                slideOutHorizontally(targetOffsetX = { it / 12 }, animationSpec = motion)
                        }
                    },
                    label = "wish-page-transition"
                ) { page ->
                    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 20.dp)) {
                    when (page) {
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
                            items(data.progress.optJSONArray("achievements").objects(),key={it.optString("code")}) { a ->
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
                            item { Text("全部商城奖励 · 价格及免费概率"); TextButton(onClick={tab=12}){Text("开启心愿推荐转盘")} }
                            items(prizes,key={it.optString("id")}) { p -> Panel {
                                Text(p.optString("name"), fontWeight = FontWeight.Bold)
                                Text(p.optInt("points").toString() + " 积分")
                                Text("免费抽中概率 " + (p.optInt("free_ppm") / 10000.0) + "%")
                                if (!data.admin) {
                                    val reward = data.wallet.optInt("battle") + data.wallet.optInt("promo")
                                    val price = p.optInt("points")
                                    val coupons = ownedCoupons
                                    coupons.forEach { coupon ->
                                        val couponName=when(coupon.optInt("code")){29->"心愿折扣券";31->"终极心愿券";else->"商城优惠卡"}
                                        val discount=when(coupon.optInt("code")){29->minOf(price/5,60);31->minOf(price,100);else->minOf(price/10,30)}
                                        val payable=price-discount
                                        val principal=(payable-reward).coerceAtLeast(0)
                                        OutlinedButton(enabled=canAct && principal<=data.wallet.optInt("heart"),onClick={
                                            propose("/shop/exchange",JSONObject().put("prize_id",p.optString("id")).put("use_heart",principal>0)
                                                .put("expected_price",payable).put("expected_heart",principal).put("discount_card_id",coupon.optString("id")),
                                                "使用 $couponName：原价 $price，优惠 $discount，实付 $payable 积分，其中本金 $principal 积分。确认后预留卡片，取消订单返还。")
                                        }){Text("$couponName · $payable 积分")}
                                    }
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
                            if (!data.admin) item { WishEditor(prizes, canAct, ::propose); TextButton(onClick={tab=12}){Text("随机心愿推荐")} }
                            items(data.progress.optJSONArray("wishes").objects(),key={it.optString("slot")}) { w ->
                                Panel {
                                    Text(w.optJSONObject("prize")?.optString("name") ?: "心愿", fontWeight = FontWeight.Bold)
                                    LinearProgressIndicator(progress = { (w.optInt("progress") / 100f).coerceIn(0f,1f) },
                                        modifier = Modifier.fillMaxWidth())
                                    Text(w.optInt("progress").toString() + "%")
                                }
                            }
                            item { Text("幸运收藏图鉴", fontWeight = FontWeight.Bold) }
                            items(data.progress.optJSONArray("collection").objects(),key={it.optString("id")}) { p ->
                                Panel { Text(p.optString("name")); Text(if (p.optBoolean("lit")) "已点亮" else "未点亮") }
                            }
                        }
                        3 -> {
                            item { Text("已获得的道具"); TextButton(onClick={tab=12}){Text("开启道具推荐转盘")} }
                            items(inventory,key={it.optString("id")}) { card ->
                                Panel { Text((catalog[card.optInt("code")] ?: rareCatalog[card.optInt("code")])?.optString("name") ?: "道具")
                                    Text(card.optString("state"))
                                    if(card.optInt("code")==30 && card.optString("state")=="owned" && !data.admin) Button(enabled=canAct,onClick={
                                        propose("/game/cards/rare-open",JSONObject().put("card_id",card.optString("id")),"免费开启梦幻宝箱，随机获得一张基础道具。")
                                    }){Text("免费开启宝箱")}
                                    if(card.optInt("code")==15) Text("任务：淘汰 "+card.optInt("task_kills")+" · 排名≤"+card.optInt("task_rank")+" · 奖励最多 "+card.optInt("task_reward")+" 积分") }
                            }
                            item { Text("基础道具 · 23张", fontWeight = FontWeight.Bold) }
                            items(catalogRows,key={it.optInt("code")}) { card ->
                                    Panel {
                                        Text(card.optString("name"))
                                        Text(card.optString("effect"))
                                        if (card.optBoolean("purchasable") && !data.admin) {
                                            Button(enabled = canAct && data.wallet.optInt("battle") >= card.optInt("price"), onClick = {
                                                propose("/game/cards/buy",JSONObject().put("code",card.optInt("code")), "购买 " + card.optString("name") + "，消耗 " + card.optInt("price") + " 战绩积分")
                                            }) { Text("购买 " + card.optInt("price") + " 分") }
                                        } else if (card.optBoolean("purchasable")) {
                                            Text("价格："+card.optInt("price")+" 战绩积分")
                                        } else {
                                            Text(when(card.optString("availability")) {
                                                "free_action" -> "免费休战"
                                                "drop_only" -> "免费里程碑掉落"
                                                else -> "尚未开放"
                                            })
                                        }
                                    }
                            }
                            item { Text("稀有道具 · 8张", fontWeight = FontWeight.Bold) }
                            items(rareCatalogRows,key={it.optInt("code")}) { card ->
                                Panel {
                                    Text(card.optString("rarity")+" · "+card.optString("name"),fontWeight=FontWeight.Bold)
                                    Text(card.optString("effect"))
                                    if(card.optString("availability")=="milestone_only") {
                                        Text("累计对局："+card.optInt("played")+" / "+card.optInt("required_matches"))
                                        if(card.optBoolean("claimed")) Text("已领取")
                                        else if(!data.admin) Button(enabled=canAct&&card.optBoolean("claimable"),onClick={
                                            propose("/game/cards/rare-claim",JSONObject().put("code",card.optInt("code")),"免费领取 "+card.optString("name"))
                                        }){Text("免费领取")}
                                    } else Text("尚未开放 · 不收费抽卡")
                                }
                            }
                        }
                        4 -> {
                            val names = prizeNames
                            item { Text("奖励兑换与中奖订单") }
                            items(data.orders.objects(),key={it.optString("id")}) { order -> Panel {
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
                                items(data.draws.objects(),key={it.optString("id")}) { draw ->
                                    Panel {
                                        Text(draw.optString("kind") + " · " + draw.optString("state"))
                                        val prize = prizeById[draw.optString("prize")]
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
                            item { GamePlanEditor(data.admin,data.cards,data.plans,data.rules,canAct,::propose); TextButton(onClick={tab=12}){Text("开启契约或道具推荐转盘")} }
                            item { RewardTaskPanel(data.admin,data.cards,data.plans,data.offers,data.rules,canAct,::propose) }
                            items(planRows,key={"plan-"+it.optString("match_id")}) { plan ->
                                GamePlanRecord(plan,canAct,::propose)
                            }
                        }
                        8 -> {
                            if(data.admin) item { ChallengeEditor(data.latestMatch,data.rules,canAct,::propose) }
                            item { Text("趣味挑战记录",fontWeight=FontWeight.Bold); TextButton(onClick={tab=12}){Text("挑战推荐转盘")} }
                            if(data.offers.length()==0) item { Text("暂无挑战") }
                            items(data.offers.objects(),key={"offer-"+it.optString("match_id")}) { offer ->
                                ChallengeRecord(offer,data.rules,data.admin,canAct,::propose)
                            }
                        }
                        9 -> {
                            val hasOpenPlan=hasOpenPlanCached
                            item { Text("虚拟藏宝阁 · 自愿收藏",fontWeight=FontWeight.Bold); TextButton(onClick={tab=12}){Text("收藏推荐转盘")} }
                            if(data.vault.length()==0) item { Text("暂无虚拟收藏凭证") }
                            items(data.vault.objects(),key={"vault-"+it.optString("id")}) { entry ->
                                VaultRecord(entry,data.admin,hasOpenPlan,canAct,data.cards,::propose)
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
                            if (reviewPreview) item {
                                OutlinedButton(
                                    onClick = {
                                        wheelResult = WheelOutcome(
                                            listOf("真心话","积分 +1","积分 +2","积分 +3","积分 +5","积分 +10"),
                                            3,
                                            "本地转盘预览完成",
                                            "仅用于动画与显示验收，不产生积分或任何业务记录。"
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("本地转盘动画预览") }
                            }
                            item { SettlementSpinHeader(data.spin,data.admin,canAct,::propose,showAdminControls=!data.admin) }
                            val results=data.spin.optJSONArray("history").objects()
                            if(results.isEmpty()) item { Text("暂无结算转盘记录") }
                            items(results,key={"spin-"+it.optString("match_id")}) { record ->
                                SpinRecord(record, data.admin, canAct, ::propose,
                                    previewTopic = if (reviewPreview) { outcome -> wheelResult = outcome } else null)
                            }
                        }
                        12 -> {
                            item { ChoiceWheelPanel(data.wheelChoices,data.admin,hasOpenPlanCached,canAct,{tab=it},::propose,allowAdminPreset=!data.admin) }
                        }
                        13 -> {
                            item { Text("积分流水 · 最近200笔",fontWeight=FontWeight.Bold) }
                            val rows=data.ledger.objects()
                            if(rows.isEmpty()) item { Text("暂无积分流水") }
                            items(rows,key={"ledger-"+it.optString("id")}) { row ->
                                val battle=row.optInt("battle")
                                val promo=row.optInt("promo")
                                val heart=row.optInt("heart")
                                val label=when(row.optString("kind")) {
                                    "welcome"->"初始赠送积分"
                                    "match"->"战绩结算"
                                    "comfort"->"未中奖安慰积分"
                                    "spin_reward"->"幸运结算奖励"
                                    "fee_principal"->"陪玩费转换本金"
                                    "refund_hold"->"申请退款锁定本金"
                                    "refund_cancel"->"取消退款返还本金"
                                    "exchange"->"商城兑换"
                                    "exchange_cancel"->"取消订单返还"
                                    "claim"->"自选奖池兑奖"
                                    "card_buy"->"购买道具"
                                    "game_choice"->"自愿挑战扣分"
                                    "achievement"->"领取成就"
                                    "fee_bonus"->"费用赠送积分释放"
                                    else->row.optString("kind")
                                }
                                fun signed(n:Int)=if(n>0) "+$n" else n.toString()
                                Panel {
                                    Text(label,fontWeight=FontWeight.Bold)
                                    Text(row.optString("day")+" · "+row.optString("week"),style=MaterialTheme.typography.bodySmall)
                                    Text("战绩积分 ${signed(battle)} · 奖励积分 ${signed(promo)} · 心愿本金 ${signed(heart)}")
                                    if(row.optString("ref").isNotBlank()) Text("关联记录："+row.optString("ref").take(18),style=MaterialTheme.typography.bodySmall)
                                }
                            }
                            if(data.admin) {
                                item { Text("奖励预算流水 · 管理员可见",fontWeight=FontWeight.Bold) }
                                val budgets=data.budgetLedger.objects()
                                if(budgets.isEmpty()) item { Text("暂无预算流水") }
                                items(budgets,key={"budget-"+it.optString("id")}) { row ->
                                    val amount=row.optInt("amount")
                                    val signed=if(amount>0) "+$amount" else amount.toString()
                                    val label=when(row.optString("kind")) {
                                        "initial_funding"->"初始奖励预算"
                                        "migration_opening_balance"->"旧账预算期初余额"
                                        "fund"->"管理员追加预算"
                                        "exchange_reserve"->"商城兑换预留"
                                        "exchange_cancel"->"取消商城订单返还"
                                        "free_draw_reserve"->"每日免费抽奖预留"
                                        "custom_draw_reserve"->"自选奖池中奖预留"
                                        "custom_draw_decline"->"放弃中奖返还预算"
                                        else->row.optString("kind")
                                    }
                                    Panel {
                                        Text(label,fontWeight=FontWeight.Bold)
                                        Text("预算变动 $signed 积分")
                                        Text(row.optString("created"),style=MaterialTheme.typography.bodySmall)
                                        if(row.optString("ref").isNotBlank()) Text("关联记录："+row.optString("ref").take(18),style=MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        14 -> {
                            item { GrowthPanel(data.growth,data.progress) }
                        }
                        15 -> {
                            if(data.admin) {
                                item { Text("管理员控制中心",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold) }
                                item { Text("下一次玩法与真心话指定统一在此管理；每次保存、取消或账户关联均需二次确认并留痕。",style=MaterialTheme.typography.bodySmall) }
                                item { SettlementSpinHeader(data.spin,true,canAct,::propose,showAdminControls=true) }
                                item { ChoiceWheelPanel(data.wheelChoices,true,hasOpenPlanCached,canAct,{tab=it},::propose,allowAdminPreset=true) }
                                val profiles=data.accounts.objects()
                                val bound=profiles.any{it.optString("state")=="active"}
                                item { Panel {
                                    Text("注册用户",fontWeight=FontWeight.Bold)
                                    Text("仅管理员可见手机号与昵称。手机号未经过短信验证，仅作为账户识别信息；必须人工核对本人后才能关联。现有私人账本只允许关联一个陪玩账号，绑定后不可转绑。")
                                } }
                                if(profiles.isEmpty()) item { Text("暂无注册用户") }
                                items(profiles,key={it.optString("phone")}) { row ->
                                    Panel {
                                        Text(row.optString("nickname"),fontWeight=FontWeight.Bold)
                                        Text(row.optString("phone"))
                                        Text(if(row.optString("state")=="active") "已关联" else "已注册 · 未关联")
                                        if(!bound&&row.optString("state")=="pending") Button(enabled=canAct,onClick={
                                            propose("/admin/accounts/activate",JSONObject().put("phone",row.optString("phone")),
                                                "确认将现有私人账本关联给 "+row.optString("nickname")+"（"+row.optString("phone")+"）。仅关联一次，请确认本人。")
                                        }){Text("确认关联")}
                                    }
                                }
                                item { Text("管理员操作留痕 · 最近100条",fontWeight=FontWeight.Bold) }
                                val auditRows=data.adminAudit.optJSONArray("events").objects()
                                if(auditRows.isEmpty()) item { Text("暂无管理员操作记录") }
                                items(auditRows,key={"admin-audit-"+it.optString("id")}) { row ->
                                    val action=row.optString("action")
                                    val title=when(action) {
                                        "wheel_preset"->"调整下一次指定玩法"
                                        "truth_preset"->"调整真心话指定题目"
                                        "account_activate"->"关联陪玩账户"
                                        "fund"->"追加奖励预算"
                                        "fulfill"->"确认奖品兑现"
                                        "match"->"录入对局战绩"
                                        "offer"->"指定下一局挑战"
                                        "fee_create"->"创建陪玩费用单"
                                        "fee_settle"->"结算陪玩费用"
                                        "refund_paid"->"确认退款已支付"
                                        "admin_action"->"管理员操作"
                                        else->action
                                    }
                                    val request=row.optJSONObject("request")?:JSONObject()
                                    val result=row.optJSONObject("result")?:JSONObject()
                                    val detail=when(action) {
                                        "fund"->"追加 "+request.optInt("points")+" 奖励积分 · 当前预算 "+result.optInt("budget")
                                        "match"->"对局 "+request.optString("match_id")+" · 淘汰 "+request.optInt("kills")+" · 排名 "+request.optInt("rank")+" · 实际入账 "+result.optInt("earned")+" 分"
                                        "offer"->"对局 "+request.optString("match_id")+" · 第"+request.optInt("level")+"级任务 · 编号 "+request.optInt("task")
                                        "wheel_preset"->{
                                            val kind=when(request.optString("kind")){"gift"->"心愿礼物";"contract"->"特殊契约";"card"->"背包道具";"vault"->"藏宝阁";"challenge"->"趣味挑战";else->"玩法"}
                                            val label=result.optJSONObject("preset")?.optString("label")?.takeIf{it.isNotBlank()}?:if(request.isNull("value"))"恢复随机" else request.optString("value")
                                            "$kind · $label"
                                        }
                                        "truth_preset"->if(request.optBoolean("question_configured"))"已设置下一次指定题目" else "已清除指定题目，恢复随机"
                                        "fee_create"->"费用单 "+request.optString("fee_id")+" · "+request.optInt("cents")+" 分"
                                        "fee_settle"->"费用单 "+request.optString("id")+" · 心愿本金 "+result.optInt("heart_points")+" · 现金 "+result.optInt("cash_cents")+" 分"
                                        "refund_paid"->"退款 "+request.optString("id")+" · 已确认 "+result.optInt("cash_cents")+" 分"
                                        "fulfill"->"订单 "+request.optString("id")+" · "+result.optString("state")
                                        "account_activate"->"绑定手机号尾号 "+row.optString("target").takeLast(4)
                                        else->"操作已提交并记录"
                                    }
                                    Panel {
                                        Text(title,fontWeight=FontWeight.Bold)
                                        Text(row.optString("created"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                        if(detail.isNotBlank()) Text(detail,style=MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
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
