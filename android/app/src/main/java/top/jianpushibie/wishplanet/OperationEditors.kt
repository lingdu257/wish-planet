package top.jianpushibie.wishplanet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

@Composable
internal fun WishEditor(prizes: List<JSONObject>, enabled: Boolean, propose: (String, JSONObject, String) -> Unit) {
    var slot by remember { mutableStateOf("short") }
    var chosen by remember { mutableStateOf("") }
    var open by remember { mutableStateOf(false) }
    val slots = listOf("short" to "短期", "medium" to "中期", "long" to "长期")
    val prize = prizes.firstOrNull { it.optString("id") == chosen }
    Panel {
        Text("设置心愿", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            slots.forEach { (code, title) ->
                FilterChip(selected = slot == code, onClick = { slot = code }, label = { Text(title) }, enabled = enabled)
            }
        }
        Box {
            OutlinedButton(onClick = { open = true }, enabled = enabled && prizes.isNotEmpty()) {
                Text(prize?.optString("name") ?: "选择心愿礼物")
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                prizes.forEach { p ->
                    DropdownMenuItem(text = { Text(p.optString("name") + " · " + p.optInt("points") + "分") },
                        onClick = { chosen = p.optString("id"); open = false })
                }
            }
        }
        Button(enabled = enabled && prize != null, onClick = {
            propose("/progress/wishes", JSONObject().put("slot",slot).put("prize_id",chosen), "设置心愿，不消耗积分")
        }) { Text("保存心愿") }
    }
}

@Composable
internal fun DrawEditor(prizes: List<JSONObject>, wallet: JSONObject, enabled: Boolean,
                        propose: (String, JSONObject, String) -> Unit) {
    var selected by remember { mutableStateOf(setOf<String>()) }
    val chosen = prizes.filter { it.optString("id") in selected }
    val odds = chosen.sumOf { it.optInt("custom_ppm") }
    Panel {
        Text("每日免费宝箱", style = MaterialTheme.typography.titleLarge)
        Text("全部奖品均有机会获得；每日资格、保底和结果以服务器为准。")
        Button(enabled = enabled, onClick = { propose("/draw/free",JSONObject(),"开启每日免费宝箱，不扣积分") },
            modifier = Modifier.fillMaxWidth()) { Text("免费开启") }
    }
    Panel {
        Text("自定义心愿奖池", style = MaterialTheme.typography.titleLarge)
        Text("选1～8件奖励；单件概率固定。抽取免费，中奖后可以自愿使用20战绩积分兑换，也可以免费放弃。心愿本金不参与。")
        Text("已选 ${chosen.size}/8 · 总中奖率 " + String.format(Locale.ROOT, "%.4f%%",odds/10000.0))
        for (p in prizes) {
            val id = p.optString("id")
            val checked = id in selected
            val allowed = enabled && (checked || selected.size < 8)
            Row(modifier = Modifier.fillMaxWidth().toggleable(
                value = checked, enabled = allowed, role = Role.Checkbox,
                onValueChange = { value -> selected = if (value) selected + id else selected - id }
            ).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked, onCheckedChange = null, enabled = allowed)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.optString("name"))
                    Text(p.optInt("points").toString() + "分", style = MaterialTheme.typography.bodySmall)
                }
                Text(String.format(Locale.ROOT, "%.4f%%",p.optInt("custom_ppm")/10000.0))
            }
            HorizontalDivider()
        }
        Button(enabled = enabled && chosen.isNotEmpty() && wallet.optInt("battle") >= 20, onClick = {
            val ids = JSONArray(); chosen.forEach { ids.put(it.optString("id")) }
            propose("/draw/custom",JSONObject().put("prize_ids",ids),"免费抽取已选心愿，不预扣积分；兑换另行确认。")
        }, modifier = Modifier.fillMaxWidth()) { Text("免费抽取自选奖池") }
    }
}

@Composable
internal fun MatchEditor(plans: JSONArray, enabled: Boolean, propose: (String, JSONObject, String) -> Unit) {
    val activeId = (0 until plans.length()).mapNotNull { plans.optJSONObject(it) }
        .firstOrNull { it.optString("state") == "open" }?.optString("match_id")?.takeIf { it.isNotBlank() }
    var id by rememberSaveable { mutableStateOf(java.util.UUID.randomUUID().toString()) }
    var kills by rememberSaveable { mutableStateOf<Int?>(null) }
    var rank by rememberSaveable { mutableStateOf<Int?>(null) }
    var rescues by rememberSaveable { mutableIntStateOf(0) }
    var revenge by rememberSaveable { mutableIntStateOf(0) }
    var grenades by rememberSaveable { mutableIntStateOf(0) }
    var squads by rememberSaveable { mutableIntStateOf(0) }
    var task by rememberSaveable { mutableIntStateOf(0) }
    var bossAlive by rememberSaveable { mutableStateOf(false) }
    var bossZero by rememberSaveable { mutableStateOf(false) }
    var teamwork by rememberSaveable { mutableStateOf(false) }
    var social by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var newRound by remember { mutableStateOf(false) }

    fun resetFields() {
        kills=null; rank=null; rescues=0; revenge=0; grenades=0; squads=0; task=0
        bossAlive=false; bossZero=false; teamwork=false; social=false; advanced=false
    }
    // Use the server's agreed plan ID. After settlement keep the ID, rather
    // than silently issuing a fresh ID for a potentially identical match.
    LaunchedEffect(activeId) {
        if (activeId != null && id != activeId) {
            id=activeId
            resetFields()
        }
    }
    val matchId=activeId ?: id
    val k=kills
    val r=rank
    val valid=k!=null && r!=null && k in 0..100 && r in 1..100 &&
        grenades+4*squads<=k && (!bossZero || bossAlive)
    Panel {
        Text("快速录入战绩", style=MaterialTheme.typography.titleLarge, fontWeight=FontWeight.Bold)
        Text(if(activeId!=null) "已自动关联下一局计划与道具" else "普通对局 · 编号自动生成")
        Text("编号："+matchId.takeLast(12),style=MaterialTheme.typography.bodySmall)
        Text("只需选择淘汰数与实际排名；额外奖励按需要展开。无需截图。")
        MatchChoice("有效淘汰",kills,0..100,enabled) { n ->
            kills=n
            if (grenades+4*squads>n) { grenades=0; squads=0 }
        }
        Row(modifier=Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf(0,5,10,15,20).forEach { n ->
                FilterChip(selected=kills==n,onClick={
                    kills=n
                    if(grenades+4*squads>n){grenades=0;squads=0}
                },label={Text(n.toString())},enabled=enabled)
            }
        }
        MatchChoice("实际排名",rank,1..100,enabled){rank=it}
        Row(modifier=Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf(1,2,3,5,10).forEach { n ->
                FilterChip(selected=rank==n,onClick={rank=n},
                    label={Text(if(n==1) "吃鸡" else "第$n")},enabled=enabled)
            }
        }
        TextButton(enabled=enabled,onClick={advanced=!advanced}) {
            Text(if(advanced) "收起额外奖励" else "展开额外奖励（可选）")
        }
        AnimatedVisibility(
            visible=advanced,
            enter=expandVertically(animationSpec=spring<IntSize>(dampingRatio=0.9f,stiffness=Spring.StiffnessMediumLow)),
            exit=shrinkVertically(animationSpec=spring<IntSize>(dampingRatio=0.9f,stiffness=Spring.StiffnessMediumLow))
        ) {
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                MatchChoice("有效救援",rescues,0..2,enabled){rescues=it}
                MatchChoice("有效复仇",revenge,0..2,enabled){revenge=it}
                MatchChoice("手雷淘汰（不与灭队重叠）",grenades,0..((kills ?: 0)-4*squads).coerceAtLeast(0),enabled && kills!=null){grenades=it}
                MatchChoice("满编队淘汰",squads,0..(((kills ?: 0)-grenades).coerceAtLeast(0)/4),enabled && kills!=null){squads=it}
                MatchChoice("指定任务积分",task,listOf(0,2,3,4,5),enabled){task=it}
                MatchFlag("老板存活",bossAlive,enabled){bossAlive=it;if(!it)bossZero=false}
                MatchFlag("老板零淘汰",bossZero,enabled&&bossAlive){bossZero=it}
                MatchFlag("本局最佳配合",teamwork,enabled){teamwork=it}
                MatchFlag("双方同意的互动任务已完成",social,enabled){social=it}
            }
        }
        val extras = listOf(
            rescues.takeIf{it>0}?.let{"救援 $it"},
            revenge.takeIf{it>0}?.let{"复仇 $it"},
            grenades.takeIf{it>0}?.let{"手雷 $it"},
            squads.takeIf{it>0}?.let{"灭队 $it"},
            task.takeIf{it>0}?.let{"任务 $it 分"},
            "老板存活".takeIf{bossAlive},"老板零淘汰".takeIf{bossZero},
            "最佳配合".takeIf{teamwork},"互动完成".takeIf{social}
        ).filterNotNull().joinToString("、").ifBlank{"无"}
        Text("额外奖励：$extras",style=MaterialTheme.typography.bodySmall)
        Button(enabled=enabled&&valid,onClick={
            val body=JSONObject().put("match_id",matchId).put("kills",k!!).put("rank",r!!)
                .put("rescues",rescues).put("revenge",revenge).put("grenades",grenades).put("squad_wipes",squads)
                .put("task",task).put("boss_alive",bossAlive).put("boss_zero",bossZero)
                .put("teamwork",teamwork).put("social_completed",social)
            propose("/admin/matches",body,"确认真实战绩：淘汰 $k，排名第 $r。额外奖励：$extras。最终积分由服务器计算。")
        },modifier=Modifier.fillMaxWidth()){Text("确认战绩结算")}
        OutlinedButton(enabled=enabled&&activeId==null,onClick={newRound=true},modifier=Modifier.fillMaxWidth()){
            Text("开始录入新一局")
        }
        Text("同一局重试沿用原编号；已结算后才开始下一局。",style=MaterialTheme.typography.bodySmall)
    }
    if(newRound) {
        AlertDialog(onDismissRequest={newRound=false},title={Text("新的一局")},
            text={Text("确认上一局已结算或不再录入？这会清空表单并生成新编号。不要将同一局再次作为新局提交。")},
            confirmButton={TextButton(enabled=enabled&&activeId==null,onClick={
                id=java.util.UUID.randomUUID().toString();resetFields();newRound=false
            }){Text("新一局")}},
            dismissButton={TextButton(onClick={newRound=false}){Text("取消")}})
    }
}

@Composable
private fun MatchChoice(label:String,value:Int?,values:Iterable<Int>,enabled:Boolean,change:(Int)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick={expanded=true},enabled=enabled,modifier=Modifier.fillMaxWidth()){
            Text(label+"  ·  "+(value?.toString()?:"请选择")+"  ▾")
        }
        DropdownMenu(expanded=expanded&&enabled,onDismissRequest={expanded=false},
            modifier=Modifier.heightIn(max=320.dp)) {
            values.forEach { n ->
                DropdownMenuItem(text={Text(n.toString())},onClick={change(n);expanded=false})
            }
        }
    }
}

@Composable
private fun MatchFlag(label: String, value: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().toggleable(value=value, enabled=enabled, role=Role.Checkbox,
        onValueChange=change), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(value, null, enabled=enabled)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}
