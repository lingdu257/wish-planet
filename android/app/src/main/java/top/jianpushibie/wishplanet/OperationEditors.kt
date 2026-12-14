package top.jianpushibie.wishplanet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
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
internal fun MatchEditor(enabled: Boolean, propose: (String, JSONObject, String) -> Unit) {
    var id by remember { mutableStateOf("") }
    var kills by remember { mutableStateOf("0") }
    var rank by remember { mutableStateOf("1") }
    var rescues by remember { mutableStateOf("0") }
    var revenge by remember { mutableStateOf("0") }
    var grenades by remember { mutableStateOf("0") }
    var squads by remember { mutableStateOf("0") }
    var task by remember { mutableStateOf("0") }
    var bossAlive by remember { mutableStateOf(false) }
    var bossZero by remember { mutableStateOf(false) }
    var teamwork by remember { mutableStateOf(false) }
    var social by remember { mutableStateOf(false) }
    val k = kills.toIntOrNull()
    val r = rank.toIntOrNull()
    val rs = rescues.toIntOrNull()
    val rv = revenge.toIntOrNull()
    val g = grenades.toIntOrNull()
    val sq = squads.toIntOrNull()
    val t = task.toIntOrNull()
    val matchId = id.trim()
    val valid = matchId.length in 8..128 && k != null && k in 0..100 &&
        r != null && r in 1..100 && rs != null && rs in 0..2 && rv != null && rv in 0..2 &&
        g != null && g in 0..100 && sq != null && sq in 0..25 && g+4*sq <= k &&
        t != null && (t == 0 || t in 2..5)
    Panel {
        Text("管理员手动战绩", fontWeight = FontWeight.Bold)
        Text("请填写真实对局信息。每局唯一编号，最终积分由服务器计算。重复使用已结算的编号会被拒绝。")
        OutlinedTextField(id, { id = it.take(128) }, label = { Text("对局编号（至少8字符）") },
            singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
        MatchNumber("有效淘汰",kills,{ kills=it },enabled)
        MatchNumber("排名",rank,{ rank=it },enabled)
        MatchNumber("有效救援（0～2）",rescues,{ rescues=it },enabled)
        MatchNumber("有效复仇（0～2）",revenge,{ revenge=it },enabled)
        MatchNumber("手雷淘汰（不与灭队重叠）",grenades,{ grenades=it },enabled)
        MatchNumber("独立满编队淘汰数",squads,{ squads=it },enabled)
        MatchNumber("指定任务积分（0或2～5）",task,{ task=it },enabled)
        MatchFlag("老板存活",bossAlive,enabled) { bossAlive = it; if (!it) bossZero=false }
        MatchFlag("老板零淘汰",bossZero,enabled && bossAlive) { bossZero=it }
        MatchFlag("本局最佳配合",teamwork,enabled) { teamwork=it }
        MatchFlag("双方同意的互动任务已完成",social,enabled) { social=it }
        Button(enabled = enabled && valid, onClick = {
            val body=JSONObject().put("match_id",matchId).put("kills",k!!).put("rank",r!!)
                .put("rescues",rs!!).put("revenge",rv!!).put("grenades",g!!).put("squad_wipes",sq!!)
                .put("task",t!!).put("boss_alive",bossAlive).put("boss_zero",bossZero)
                .put("teamwork",teamwork).put("social_completed",social)
            propose("/admin/matches",body,"结算对局 $matchId：淘汰 $k，排名 $r。积分以服务器计算为准。")
        }, modifier = Modifier.fillMaxWidth()) { Text("确认战绩结算") }
    }
}

@Composable
private fun MatchNumber(label: String, value: String, change: (String) -> Unit, enabled: Boolean) {
    OutlinedTextField(value, { change(it.filter(Char::isDigit).take(3)) },
        label = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        enabled = enabled, singleLine = true, modifier = Modifier.fillMaxWidth())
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
