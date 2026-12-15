package top.jianpushibie.wishplanet

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID

private fun JSONArray?.choiceRows():List<JSONObject> =
    if(this==null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
internal fun choiceTitle(kind:String):String=when(kind){
    "gift"->"心愿礼物";"contract"->"特殊契约";"card"->"背包道具";"vault"->"藏宝阁";"challenge"->"趣味挑战";else->"玩法"
}

@Composable
internal fun ChoiceWheelPanel(feed:JSONObject,admin:Boolean,hasOpenPlan:Boolean,enabled:Boolean,
                             goTo:(Int)->Unit,propose:(String,JSONObject,String)->Unit,allowAdminPreset:Boolean=true) {
    val fixedWheelAngle=remember { mutableFloatStateOf(0f) }
    val categories=remember(feed){feed.optJSONArray("categories").choiceRows()}
    var kind by remember{mutableStateOf("gift")}
    val category=remember(categories,kind){categories.firstOrNull{it.optString("kind")==kind}}
    val options=remember(category){category?.optJSONArray("options").choiceRows()?:emptyList()}
    val wheelLabels=remember(options){options.map{it.optString("label")}}
    val preset=category?.optJSONObject("preset")
    val presetInvalid=category?.optBoolean("preset_invalid")?:false
    val last=category?.optJSONObject("latest")
    var selected by remember(kind){mutableStateOf("")}
    var open by remember(kind){mutableStateOf(false)}
    var categoryOpen by remember{mutableStateOf(false)}
    val selectedRow=remember(options,selected){options.firstOrNull{it.optString("value")==selected}}
    Panel {
        Text("百变玩法转盘",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        Text("抽取推荐内容，再确认使用。")
        Box {
            OutlinedButton(enabled=enabled,onClick={categoryOpen=true},modifier=Modifier.fillMaxWidth()){
                Text(choiceTitle(kind)+" ▾")
            }
            DropdownMenu(expanded=categoryOpen,onDismissRequest={categoryOpen=false}){
                categories.forEach { c ->
                    DropdownMenuItem(text={Text(choiceTitle(c.optString("kind")))},onClick={kind=c.optString("kind");categoryOpen=false})
                }
            }
        }
        if(options.isEmpty()) Text("当前没有可选内容")
        else Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
            WheelGraphic(wheelLabels,fixedWheelAngle,Modifier.size(230.dp))
        }
        if(preset!=null) {
            Text("下一次 · 管理员指定",color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
            Text(preset.optString("label"))
        } else if(admin&&presetInvalid) {
            Text("上一次指定内容已失效，玩家无法选择；请清除或重新指定。",color=MaterialTheme.colorScheme.error)
        }
        if(admin && allowAdminPreset) {
            Box {
                OutlinedButton(enabled=enabled&&options.isNotEmpty(),onClick={open=true},modifier=Modifier.fillMaxWidth()){
                    Text(selectedRow?.optString("label")?:"设置下一次指定内容")
                }
                DropdownMenu(expanded=open,onDismissRequest={open=false},modifier=Modifier.heightIn(max=360.dp)){
                    options.forEach { v ->
                        DropdownMenuItem(text={Text(v.optString("label"))},onClick={selected=v.optString("value");open=false})
                    }
                }
            }
            Button(enabled=enabled&&selectedRow!=null,onClick={
                propose("/admin/wheel/preset",JSONObject().put("kind",kind).put("value",selected),
                    "设置可见的指定内容："+selectedRow?.optString("label"))
            }){Text("保存指定")}
            OutlinedButton(enabled=enabled&&(preset!=null||presetInvalid),onClick={
                propose("/admin/wheel/preset",JSONObject().put("kind",kind).put("value",JSONObject.NULL),if(presetInvalid)"清除失效指定内容，恢复随机推荐" else "恢复随机推荐")
            }){Text(if(presetInvalid)"清除失效指定" else "恢复随机")}
        }else if(admin) {
            Text("管理员指定玩法请在管理中心统一设置。",style=MaterialTheme.typography.bodySmall)
        }else{
            Button(enabled=enabled&&options.isNotEmpty(),onClick={
                propose("/wheel/recommend",JSONObject().put("kind",kind).put("mode","random"),"开启"+choiceTitle(kind)+"随机推荐转盘")
            },modifier=Modifier.fillMaxWidth()){Text("开启随机转盘")}
            if(preset!=null) OutlinedButton(enabled=enabled,onClick={
                propose("/wheel/recommend",JSONObject().put("kind",kind).put("mode","designated").put("expected",preset.optString("value")),
                    "选择管理员指定内容："+preset.optString("label"))
            },modifier=Modifier.fillMaxWidth()){Text("选择指定内容")}
        }
        if(last!=null){
            HorizontalDivider()
            Text(if(last.optString("mode")=="designated")"上次指定结果" else "上次随机结果")
            Text(last.optString("label"),style=MaterialTheme.typography.titleMedium)
            val value=last.optString("value")
            val available=options.any{it.optString("value")==value}
            if(!admin&&available){
                when(kind){
                    "gift"->{
                        Button(enabled=enabled,onClick={
                            propose("/progress/wishes",JSONObject().put("slot","short").put("prize_id",value),"设为短期心愿，不消耗积分")
                        }){Text("设为短期心愿")}
                        TextButton(onClick={goTo(1)}){Text("前往商城")}
                    }
                    "contract","card","vault"->{
                        if(kind=="card"&&last.optString("label")=="藏宝阁折扣卡"){
                            Text("在藏宝阁恢复任务中装备此卡。")
                            TextButton(onClick={goTo(9)}){Text("前往藏宝阁")}
                        }else if(kind=="card"&&last.optString("label") in listOf("商城优惠卡","心愿折扣券","终极心愿券")){
                            Text("在商城确认折扣金额和本金后使用。")
                            TextButton(onClick={goTo(1)}){Text("前往商城")}
                        }else if(kind=="card"&&last.optString("label") in listOf("双重契约卡","女王特权卡")){
                            Text("在计划页选择对应契约或趣味任务。")
                            TextButton(onClick={goTo(7)}){Text("前往计划")}
                        }else if(kind=="card"&&last.optString("label")=="真心话反转卡"){
                            Text("在本轮真心话选题前邀请交换提问权。")
                            TextButton(onClick={goTo(11)}){Text("前往结算转盘")}
                        }else if(kind=="card"&&last.optString("label")=="梦幻宝箱"){
                            Text("在背包免费开启梦幻宝箱。")
                            TextButton(onClick={goTo(3)}){Text("前往背包")}
                        }else if(kind=="card"&&last.optString("label")=="幸运宝箱卡"){
                            Text("先在计划页查看固定任务目标与奖励，再确认装备。")
                            TextButton(onClick={goTo(7)}){Text("前往计划")}
                        }else if(kind=="card"&&last.optString("label") in listOf("重生卡","特赦卡","改命卡","偷天换日卡")){
                            Text("在额外奖励任务页面选择适用目标后使用。")
                            TextButton(onClick={goTo(7)}){Text("前往任务计划")}
                        }else Button(enabled=enabled&&!hasOpenPlan,onClick={
                            val body=JSONObject().put("match_id",UUID.randomUUID().toString()).put("tier",if(kind=="contract")value.toInt() else 0)
                            if(kind=="card")body.put("card_id",value)
                            if(kind=="vault")body.put("vault_id",value)
                            propose("/game/plans",body,"确认下一局计划："+last.optString("label"))
                        }){Text(if(hasOpenPlan)"已有下一局计划" else "用于下一局")}
                    }
                    "challenge"->Text("挑战推荐已生成；前往挑战页面参考选择，仍需双方自愿确认。")
                }
            }
            if(kind=="challenge") TextButton(onClick={goTo(8)}){Text("前往挑战")}
        }
    }
}
