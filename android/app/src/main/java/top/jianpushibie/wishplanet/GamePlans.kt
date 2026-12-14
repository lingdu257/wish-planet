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

private fun JSONArray?.rows(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

@Composable
internal fun GamePlanEditor(admin: Boolean, cards: JSONObject, plans: JSONArray,
                            rules: JSONObject, enabled: Boolean,
                            propose: (String,JSONObject,String)->Unit) {
    val existing = plans.rows().firstOrNull { it.optString("state")=="open" }
    val catalog=cards.optJSONArray("catalog").rows().associateBy { it.optInt("code") }
    val allInventory=cards.optJSONArray("inventory").rows()
    val inventory=allInventory.filter { it.optString("state")=="owned" }
    val contracts=rules.optJSONArray("contracts").rows()
    var matchId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    var tier by remember { mutableIntStateOf(0) }
    var card by remember { mutableStateOf("") }
    var openTier by remember { mutableStateOf(false) }
    var openCard by remember { mutableStateOf(false) }
    val selected=inventory.firstOrNull { it.optString("id")==card }
    Panel {
        Text("下一局自愿计划",fontWeight=FontWeight.Bold)
        Text("奖励契约失败不自动扣分；可取消未开始的计划。无收益的增益卡按服务端规则返还。")
        if(existing!=null) {
            Text("当前计划编号："+existing.optString("match_id"))
            Text("双方可使用这个编号进行下一局战绩结算。")
            val existingCard=allInventory.firstOrNull { it.optString("id")==existing.optString("card_id") }
            val existingCardInfo=existingCard?.let { catalog[it.optInt("code")] }
            if(existingCardInfo!=null) {
                Text("已装备："+existingCardInfo.optString("name"),fontWeight=FontWeight.Bold)
                Text("效果："+existingCardInfo.optString("effect"))
            }
        } else if(admin) {
            Text("由陪玩本人选择契约及道具。管理端仅查看计划并按真实战绩结算。")
        } else {
            OutlinedTextField(matchId,{matchId=it.take(128)},label={Text("双方约定的对局编号")},
                enabled=enabled,singleLine=true,modifier=Modifier.fillMaxWidth())
            Box {
                OutlinedButton(enabled=enabled,onClick={openTier=true}){
                    Text(if(tier==0) "不选择契约" else "契约等级 $tier")
                }
                DropdownMenu(expanded=openTier,onDismissRequest={openTier=false}) {
                    DropdownMenuItem(text={Text("无契约")},onClick={tier=0;openTier=false})
                    contracts.take(6).forEachIndexed { i,c ->
                        val rankLabel=if(c.optInt("rank")>=100) "不限排名" else "排名≤${c.optInt("rank")}"
                        DropdownMenuItem(text={Text("等级 ${i+1} · 淘汰 ${c.optInt("kills")} · $rankLabel")},
                            onClick={tier=i+1;openTier=false})
                    }
                }
            }
            if(tier in 1..contracts.size) {
                val c=contracts[tier-1]
                Text("完成奖励最多 "+c.optInt("bonus")+"分，受单局及周期上限限制。")
            }
            Box {
                OutlinedButton(enabled=enabled,onClick={openCard=true}){
                    Text(selected?.let { catalog[it.optInt("code")]?.optString("name") } ?: "不装备道具")
                }
                DropdownMenu(expanded=openCard,onDismissRequest={openCard=false}) {
                    DropdownMenuItem(text={Text("不装备")},onClick={card="";openCard=false})
                    inventory.forEach { v ->
                        DropdownMenuItem(text={Text(catalog[v.optInt("code")]?.optString("name") ?: "道具")},
                            onClick={card=v.optString("id");openCard=false})
                    }
                }
            }
            if(selected!=null) {
                val info=catalog[selected.optInt("code")]
                if(info!=null) Text("效果："+info.optString("effect"),style=MaterialTheme.typography.bodySmall)
            }
            val valid=matchId.trim().matches(Regex("[A-Za-z0-9_-]{8,128}")) &&
                (card.isEmpty() || selected!=null)
            Button(enabled=enabled&&valid,onClick={
                val body=JSONObject().put("match_id",matchId.trim()).put("tier",tier)
                if(selected!=null) body.put("card_id",selected.optString("id"))
                propose("/game/plans",body,"创建下一局自愿计划；契约失败不自动扣分。")
            },modifier=Modifier.fillMaxWidth()){Text("确认下一局计划")}
            OutlinedButton(enabled=enabled,onClick={matchId=UUID.randomUUID().toString()}){
                Text("生成新的对局编号")
            }
        }
    }
}

@Composable
internal fun GamePlanRecord(plan: JSONObject, cards:JSONObject, enabled:Boolean,
                            propose:(String,JSONObject,String)->Unit) {
    val id=plan.optString("match_id")
    val state=plan.optString("state")
    val inventory=cards.optJSONArray("inventory").rows()
    val catalog=cards.optJSONArray("catalog").rows().associateBy { it.optInt("code") }
    val equipped=inventory.firstOrNull { it.optString("id")==plan.optString("card_id") }
    val equippedInfo=equipped?.let { catalog[it.optInt("code")] }
    val result=runCatching { JSONObject(plan.optString("result")) }.getOrNull()
    Panel {
        Text("对局计划",fontWeight=FontWeight.Bold)
        Text(id,style=MaterialTheme.typography.bodySmall)
        Text("契约等级："+plan.optInt("tier")+" · "+when(state){
            "open"->"待结算";"settled"->"已结算";"cancelled"->"已取消";else->"未知状态"
        })
        if(equippedInfo!=null) {
            Text("本局道具："+equippedInfo.optString("name"),fontWeight=FontWeight.Bold)
            Text("效果："+equippedInfo.optString("effect"),style=MaterialTheme.typography.bodySmall)
            Text("道具状态："+when(equipped?.optString("state")) {
                "used"->"已消耗";"owned"->"已返还";"reserved"->"装备中";else->"状态未知"
            },style=MaterialTheme.typography.bodySmall)
        }
        val social=result?.optJSONObject("social_card")
        if(social!=null) {
            Text("互动卡确认："+social.optString("name")+" · "+if(social.optBoolean("completed"))"双方确认完成" else "未完成，卡片已返还",
                style=MaterialTheme.typography.bodySmall)
        }
        if(state=="open" && id.matches(Regex("[A-Za-z0-9_-]{8,128}"))) {
            OutlinedButton(enabled=enabled,onClick={
                propose("/game/plans/$id/cancel",JSONObject(),"取消未结算计划；已装备道具按服务端规则返还。")
            }){Text("取消计划")}
        }
    }
}

