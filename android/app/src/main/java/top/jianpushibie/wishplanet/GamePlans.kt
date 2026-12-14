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
    val catalog=(cards.optJSONArray("catalog").rows()+cards.optJSONArray("rare_catalog").rows()).associateBy { it.optInt("code") }
    val inventory=cards.optJSONArray("inventory").rows().filter { it.optString("state")=="owned" && it.optInt("code") !in listOf(5,6,7,8,13,14,28,29,30,31) }
    val contracts=rules.optJSONArray("contracts").rows()
    val groups=rules.optJSONArray("penalties")
    val challengeNames=(0 until (groups?.length()?:0)).flatMap{i->val g=groups?.optJSONArray(i);(0 until (g?.length()?:0)).map{j->g?.optString(j).orEmpty()}}
    var matchId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    var tier by remember { mutableIntStateOf(0) }
    var extraTier by remember { mutableIntStateOf(0) }
    var challengeTask by remember { mutableIntStateOf(-1) }
    var openChallenge by remember { mutableStateOf(false) }
    var openExtra by remember { mutableStateOf(false) }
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
            challengeNames.getOrNull(existing.optInt("challenge_task",-1))?.let{Text("女王特权任务：$it（自愿完成）")}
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
                        DropdownMenuItem(text={Text("等级 ${i+1} · 淘汰 ${c.optInt("kills")} · 排名 ≤${c.optInt("rank")}")},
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
                            onClick={card=v.optString("id");if(v.optInt("code") in listOf(15,27)) tier=0;openCard=false})
                    }
                }
            }
            if(selected?.optInt("code")==27) {
                Box {
                    OutlinedButton(enabled=enabled,onClick={openChallenge=true}){Text(challengeNames.getOrNull(challengeTask)?:"自选趣味任务")}
                    DropdownMenu(expanded=openChallenge,onDismissRequest={openChallenge=false},modifier=Modifier.heightIn(max=360.dp)){
                        challengeNames.forEachIndexed{i,name->DropdownMenuItem(text={Text(name)},onClick={challengeTask=i;openChallenge=false})}
                    }
                }
                Text("双方实际完成才消耗道具，未完成或取消返还。")
            }
            if(selected?.optInt("code")==26) {
                Box {
                    OutlinedButton(enabled=enabled,onClick={openExtra=true}){Text(if(extraTier==0) "选择第二契约" else "第二契约 $extraTier")}
                    DropdownMenu(expanded=openExtra,onDismissRequest={openExtra=false}){
                        contracts.forEachIndexed{i,c->if(i+1!=tier)DropdownMenuItem(text={Text("等级 ${i+1} · 淘汰 ${c.optInt("kills")} · 排名≤${c.optInt("rank")}")},onClick={extraTier=i+1;openExtra=false})}
                    }
                }
                Text("两项契约奖励共用单局与周期积分上限。")
            }
            if(selected?.optInt("code")==15) Text("宝箱任务：淘汰 "+selected.optInt("task_kills")+" · 排名≤"+selected.optInt("task_rank")+" · 奖励最多 "+selected.optInt("task_reward")+" 积分；请选择无契约。")
            val valid=matchId.trim().matches(Regex("[A-Za-z0-9_-]{8,128}")) &&
                (card.isEmpty() || selected!=null) && (selected?.optInt("code")!=15 || tier==0) && (selected?.optInt("code")!=26 || (tier>0 && extraTier>0 && tier!=extraTier)) && (selected?.optInt("code")!=27 || (tier==0 && challengeTask in challengeNames.indices))
            Button(enabled=enabled&&valid,onClick={
                val body=JSONObject().put("match_id",matchId.trim()).put("tier",tier)
                if(selected!=null) body.put("card_id",selected.optString("id"))
                if(selected?.optInt("code")==26) body.put("extra_tier",extraTier)
                if(selected?.optInt("code")==27) body.put("challenge_task",challengeTask)
                propose("/game/plans",body,"创建下一局自愿计划；契约失败不自动扣分。")
            },modifier=Modifier.fillMaxWidth()){Text("确认下一局计划")}
            OutlinedButton(enabled=enabled,onClick={matchId=UUID.randomUUID().toString()}){
                Text("生成新的对局编号")
            }
        }
    }
}

@Composable
internal fun GamePlanRecord(plan: JSONObject, enabled:Boolean,
                            propose:(String,JSONObject,String)->Unit) {
    val id=plan.optString("match_id")
    val state=plan.optString("state")
    Panel {
        Text("对局计划",fontWeight=FontWeight.Bold)
        Text(id,style=MaterialTheme.typography.bodySmall)
        Text("契约等级："+plan.optInt("tier")+" · "+when(state){
            "open"->"待结算";"settled"->"已结算";"cancelled"->"已取消";else->"未知状态"
        })
        if(plan.optInt("extra_tier")>0) Text("第二契约等级："+plan.optInt("extra_tier"))
        if(state=="open" && id.matches(Regex("[A-Za-z0-9_-]{8,128}"))) {
            OutlinedButton(enabled=enabled,onClick={
                propose("/game/plans/$id/cancel",JSONObject(),"取消未结算计划；已装备道具按服务端规则返还。")
            }){Text("取消计划")}
        }
    }
}


@Composable
internal fun RewardTaskPanel(admin:Boolean,cards:JSONObject,plans:JSONArray,offers:JSONArray,
                             rules:JSONObject,enabled:Boolean,propose:(String,JSONObject,String)->Unit) {
    val catalog=cards.optJSONArray("catalog").rows().associateBy{it.optInt("code")}
    val inventory=cards.optJSONArray("inventory").rows().filter{it.optString("state")=="owned"&&it.optInt("code") in 5..8}
    val tasks=cards.optJSONArray("reward_tasks").rows()
    val active=tasks.firstOrNull{it.optString("state") in listOf("ready","reserved")}
    val openPlan=plans.rows().any{it.optString("state")=="open"}
    val contracts=rules.optJSONArray("contracts").rows()
    val failed=plans.rows().filter{p->
        p.optString("state")=="settled"&&p.optInt("tier")>0&&
        runCatching{JSONObject(p.optString("result")).has("contract_success")&&!JSONObject(p.optString("result")).getBoolean("contract_success")}.getOrDefault(false)
    }.filter{p->tasks.none{it.optString("source_kind")=="retry"&&it.optString("source_match")==p.optString("match_id")}}
    val accepted=offers.rows().filter{it.optString("state")=="accepted"}
    var selection by remember{mutableStateOf("")}
    var source by remember(selection){mutableStateOf("")}
    var tier by remember(selection){mutableIntStateOf(0)}
    var menu by remember{mutableStateOf(false)}
    var sourcesOpen by remember{mutableStateOf(false)}
    var tiersOpen by remember{mutableStateOf(false)}
    val chosen=inventory.firstOrNull{it.optString("id")==selection}
    val code=chosen?.optInt("code")?:0
    val sources=if(code==5)failed else accepted
    val sourceRow=sources.firstOrNull{it.optString("match_id")==source}
    val changeTargets=buildList<Pair<JSONObject,Boolean>>{
        if(active!=null&&active.optString("state")=="ready"&&active.optString("source_kind")!="retry"&&active.optInt("rerolled")==0)add(active to false)
        cards.optJSONArray("inventory").rows().filter{it.optInt("code")==15&&it.optString("state")=="owned"&&it.optInt("task_changed")==0&&it.optInt("task_reward")>0}.forEach{add(it to true)}
    }
    val target=changeTargets.firstOrNull{it.first.optString("id")==source}?:changeTargets.firstOrNull()
    val lucky=target?.second==true
    val currentTier=if(lucky)when(target?.first?.optInt("task_kills")){5->1;8->2;10->3;else->0} else target?.first?.optInt("tier")?:0
    val changeOptions=(if(lucky)1..3 else 1..4).filter{it!=currentTier}
    val goalTier=when(code){5->sourceRow?.optInt("tier")?:0;6->1;7->tier;8->sourceRow?.optInt("level")?:0;else->0}
    val luckyGoals=listOf(JSONObject().put("kills",5).put("rank",100).put("bonus",8),JSONObject().put("kills",8).put("rank",100).put("bonus",11),JSONObject().put("kills",10).put("rank",3).put("bonus",14))
    val goal=if(code==7&&lucky)luckyGoals.getOrNull(goalTier-1) else contracts.getOrNull(goalTier-1)
    Panel {
        Text("额外奖励任务",fontWeight=FontWeight.Bold)
        Text("使用道具获得额外任务机会；失败不扣分，普通退出无需道具。")
        if(active!=null){
            val g=active.optJSONObject("goal")
            Text("当前任务：淘汰 "+(g?.optInt("kills")?:0)+" · 排名≤"+(g?.optInt("rank")?:100)+" · 奖励最多 "+(g?.optInt("bonus")?:0)+" 分")
            Text(if(active.optString("state")=="ready")"待安排" else "已安排，等待战绩结算")
            if(!admin&&active.optString("state")=="ready"){
                Button(enabled=enabled&&!openPlan,onClick={
                    propose("/game/plans",JSONObject().put("match_id",UUID.randomUUID().toString()).put("tier",0).put("reward_task_id",active.optString("id")),"确认下一局额外奖励任务；不叠加其他契约或装备。")
                }){Text("安排下一局")}
                TextButton(enabled=enabled,onClick={
                    propose("/game/reward-tasks/"+active.optString("id")+"/release",JSONObject(),"放弃当前额外任务机会，不扣积分。已使用的机会卡不返还。")
                }){Text("放弃任务")}
            }
        }
        if(!admin&&inventory.isNotEmpty()){
            Box{
                OutlinedButton(enabled=enabled,onClick={menu=true}){Text(chosen?.let{catalog[it.optInt("code")]?.optString("name")}?: "选择任务道具")}
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                    inventory.forEach{v->DropdownMenuItem(text={Text(catalog[v.optInt("code")]?.optString("name")?:"任务道具")},onClick={selection=v.optString("id");menu=false})}
                }
            }
            if(code in listOf(5,6,8)&&active==null){
                Box{
                    OutlinedButton(enabled=enabled&&sources.isNotEmpty(),onClick={sourcesOpen=true}){Text(sourceRow?.let{"对局 "+it.optString("match_id").take(12)}?:if(code==5)"选择失败契约" else "选择已接受挑战")}
                    DropdownMenu(expanded=sourcesOpen,onDismissRequest={sourcesOpen=false}){
                        sources.take(30).forEach{v->DropdownMenuItem(text={Text(v.optString("match_id").take(18)+" · "+if(code==5)"契约 "+v.optInt("tier") else "挑战 P"+v.optInt("level"))},onClick={source=v.optString("match_id");sourcesOpen=false})}
                    }
                }
            }
            if(code==7&&target!=null){
                Box{
                    OutlinedButton(enabled=enabled,onClick={sourcesOpen=true}){Text((if(lucky)"幸运宝箱任务" else "额外奖励任务")+" · "+target.first.optString("id").take(8))}
                    DropdownMenu(expanded=sourcesOpen,onDismissRequest={sourcesOpen=false}){
                        changeTargets.forEach{v->DropdownMenuItem(text={Text((if(v.second)"幸运宝箱任务" else "额外奖励任务")+" · "+v.first.optString("id").take(8))},onClick={source=v.first.optString("id");tier=0;sourcesOpen=false})}
                    }
                }
                Box{
                    OutlinedButton(enabled=enabled,onClick={tiersOpen=true}){Text(if(tier==0)"选择新任务等级" else "等级 $tier")}
                    DropdownMenu(expanded=tiersOpen,onDismissRequest={tiersOpen=false}){
                        changeOptions.forEach{v->DropdownMenuItem(text={Text("等级 $v · "+(if(lucky)luckyGoals else contracts).getOrNull(v-1)?.optInt("bonus")+" 分")},onClick={tier=v;tiersOpen=false})}
                    }
                }
            }
            if(goal!=null)Text("目标：淘汰 "+goal.optInt("kills")+" · 排名≤"+goal.optInt("rank")+" · 最多 "+goal.optInt("bonus")+" 分")
            val valid=if(code==7)target!=null&&tier in changeOptions else code in listOf(5,6,8)&&active==null&&sourceRow!=null
            Button(enabled=enabled&&valid&&goal!=null,onClick={
                val body=JSONObject().put("card_id",selection)
                if(code==7)body.put("task_id",target?.first?.optString("id")).put("tier",tier) else body.put("source_match",source)
                propose("/game/reward-actions",body,"确认使用任务道具，生成或更换已明确展示的奖励任务。道具在机会生效时消耗。")
            }){Text("确认使用道具")}
        }
        val past=tasks.filter{it.optString("state") !in listOf("ready","reserved")}.take(10)
        past.forEach{t->Text("历史任务 · "+when(t.optString("state")){"completed"->"达标";"failed"->"未达标";"released"->"已放弃";else->t.optString("state")})}
    }
}
