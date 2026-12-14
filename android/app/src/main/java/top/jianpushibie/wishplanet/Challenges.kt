package top.jianpushibie.wishplanet

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private fun JSONArray?.records(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONArray?.names(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { optString(it) }

@Composable
internal fun ChallengeEditor(latest:JSONObject, rules:JSONObject, enabled:Boolean,
                             propose:(String,JSONObject,String)->Unit) {
    val match=latest.optJSONObject("match")
    val groups=rules.optJSONArray("penalties")
    var level by remember { mutableIntStateOf(1) }
    var task by remember { mutableIntStateOf(-1) }
    var menu by remember { mutableStateOf(false) }
    val tasks=groups?.optJSONArray(level-1).names()
    val offset=(0 until level-1).sumOf { groups?.optJSONArray(it)?.length() ?: 0 }
    Panel {
        Text("发起趣味挑战",fontWeight=FontWeight.Bold)
        Text("仅限自愿的游戏内互动；对方可以免费拒绝或中途退出，不影响陪玩费。")
        if(match==null) Text("完成一局手动战绩后即可使用。")
        else {
            Text("最近一局：淘汰 ${match.optInt("kills")} · 第 ${match.optInt("rank")} 名")
            if(!latest.optBoolean("can_offer")) Text("该局已发起过挑战。")
            else {
                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    (1..4).forEach { n ->
                        FilterChip(selected=level==n,onClick={level=n;task=-1},
                            label={Text("P$n")},enabled=enabled)
                    }
                }
                Box {
                    OutlinedButton(enabled=enabled&&tasks.isNotEmpty(),onClick={menu=true},
                        modifier=Modifier.fillMaxWidth()){
                        Text(tasks.getOrNull(task) ?: "随机选择（服务器固定结果）")
                    }
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                        DropdownMenuItem(text={Text("随机")},onClick={task=-1;menu=false})
                        tasks.forEachIndexed { i,name ->
                            DropdownMenuItem(text={Text(name)},onClick={task=i;menu=false})
                        }
                    }
                }
                Button(enabled=enabled&&tasks.isNotEmpty(),onClick={
                    val body=JSONObject().put("match_id",match.optString("id"))
                        .put("level",level).put("reason","optional_challenge")
                    if(task in tasks.indices) body.put("task",offset+task)
                    propose("/admin/game/offers",body,"邀请对方参加自愿游戏挑战；可以免费拒绝。")
                },modifier=Modifier.fillMaxWidth()){Text("发出邀请")}
            }
        }
    }
}

@Composable
internal fun ChallengeRecord(row:JSONObject,rules:JSONObject,admin:Boolean,enabled:Boolean,
                              propose:(String,JSONObject,String)->Unit) {
    val groups=rules.optJSONArray("penalties")
    val names=(0 until (groups?.length() ?: 0)).flatMap { groups?.optJSONArray(it).names() }
    val id=row.optString("match_id")
    val state=row.optString("state")
    val level=row.optInt("level")
    val name=names.getOrNull(row.optInt("task",-1)) ?: "趣味挑战"
    val safe=id.matches(Regex("[A-Za-z0-9_-]{8,128}"))
    val path="/game/offers/$id"
    Panel {
        Text(name,fontWeight=FontWeight.Bold)
        Text("P$level · "+when(state){
            "offered"->"等待选择";"accepted"->"已接受";"declined"->"已拒绝"
            "withdrawn"->"已退出";"upgraded"->"已转为额外奖励任务";"completed"->"已完成";"settled"->"已处理"
            "expired"->"已过期";else->"未知状态"
        })
        if(!admin&&safe&&state=="offered"){
            Button(enabled=enabled,onClick={
                propose("$path/choose",JSONObject().put("choice","entertainment").put("shield",false),
                    "自愿接受「$name」，可随时免费退出。")
            },modifier=Modifier.fillMaxWidth()){Text("接受趣味挑战")}
            OutlinedButton(enabled=enabled,onClick={
                propose("$path/choose",JSONObject().put("choice","decline").put("shield",false),"免费拒绝挑战，不扣积分。")
            },modifier=Modifier.fillMaxWidth()){Text("免费拒绝")}
            if(level in 2..4) {
                TextButton(enabled=enabled,onClick={
                    propose("$path/choose",JSONObject().put("choice","virtual_collection").put("shield",false),
                        "生成可免费解除的虚拟收藏凭证，不涉及真实财物或现金。")
                }){Text("改为虚拟收藏挑战")}
                if(level==4) TextButton(enabled=enabled,onClick={
                    propose("$path/choose",JSONObject().put("choice","virtual_collection_ssr").put("shield",false),
                        "自愿选择SSR虚拟收藏：淘汰至少12人并吃鸡，可免费解除，不涉及真实财物。")
                }){Text("选择SSR收藏挑战")}
            }
        }
        if(!admin&&safe&&state=="accepted"){
            Button(enabled=enabled,onClick={
                propose("$path/finish",JSONObject().put("completed",true),"记录本次自愿挑战已完成。")
            }){Text("已完成")}
            OutlinedButton(enabled=enabled,onClick={
                propose("$path/finish",JSONObject().put("completed",false),"结束挑战，不扣分。")
            }){Text("免费退出")}
        }
        if(state=="settled"&&row.optInt("deduction")>0) Text("历史记录：战绩积分 -"+row.optInt("deduction"))
    }
}

@Composable
internal fun VaultRecord(row:JSONObject,admin:Boolean,hasOpenPlan:Boolean,enabled:Boolean,
                         cards:JSONObject,propose:(String,JSONObject,String)->Unit) {
    val id=row.optString("id")
    val level=row.optString("level")
    val state=row.optString("state")
    val goal=when(level){"N"->"淘汰至少6人";"R"->"淘汰至少8人，前5名";"SR"->"淘汰至少10人，前3名";"SSR"->"淘汰至少12人，吃鸡";else->"未知目标"}
    var nextId by remember(id){mutableStateOf(UUID.randomUUID().toString())}
    val discount=cards.optJSONArray("inventory").records().firstOrNull{it.optInt("code")==13&&it.optString("state")=="owned"}
    val discountedGoal=when(level){"N"->"淘汰至少5人";"R"->"淘汰至少6人，前5名";"SR"->"淘汰至少7人，前3名";"SSR"->"淘汰至少9人，吃鸡";else->""}
    Panel {
        Text(row.optString("title"),fontWeight=FontWeight.Bold)
        Text(when(state){"open"->"待恢复";"restored"->"已恢复";"released"->"已解除";else->"未知状态"})
        Text("恢复目标：$goal")
        Text("仅虚拟凭证；失败不增加惩罚，可随时免费解除。")
        if(!admin&&state=="open"&&id.matches(Regex("[A-Za-z0-9_-]{8,128}"))){
            Button(enabled=enabled&&!hasOpenPlan&&level in listOf("N","R","SR","SSR"),onClick={
                propose("/game/plans",JSONObject().put("match_id",nextId).put("tier",0).put("vault_id",id),
                    "下一局恢复虚拟收藏：$goal。失败无额外扣分。")
            },modifier=Modifier.fillMaxWidth()){Text(if(hasOpenPlan)"已有下一局计划" else "下一局恢复")}
            if(discount!=null&&discountedGoal.isNotBlank()){
                OutlinedButton(enabled=enabled&&!hasOpenPlan,onClick={
                    propose("/game/plans",JSONObject().put("match_id",nextId).put("tier",0).put("vault_id",id).put("card_id",discount.optString("id")),
                        "使用藏宝阁折扣卡：$discountedGoal。未产生实际增益时返还道具。")
                },modifier=Modifier.fillMaxWidth()){Text("装备折扣卡 · $discountedGoal")}
            }
            OutlinedButton(enabled=enabled,onClick={
                propose("/game/vault/$id/release",JSONObject(),"免费解除该虚拟凭证，不扣积分。")
            },modifier=Modifier.fillMaxWidth()){Text("免费解除")}
        }
    }
}
