package top.jianpushibie.wishplanet

import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.json.JSONArray

private fun JSONArray?.spinRows(): List<JSONObject> =
    if(this==null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

internal val truthQuestions=listOf(
    "你最喜欢吃什么东西？","你最喜欢什么颜色？","你喜欢猫还是狗？","最近有什么开心的事情？",
    "你最喜欢哪个季节？","你平时最喜欢喝什么？","你最想去哪里旅游？","你有什么奇怪的小习惯？",
    "你喜欢惊喜还是提前安排？","你最喜欢收到什么礼物？",
    "你对我的第一印象是什么？","你最喜欢我们游戏中的哪个瞬间？","你觉得我有什么优点？",
    "你觉得我有哪些需要改进的地方？","如果一起出去玩，你想去哪里？","你最喜欢怎样度过休息日？",
    "哪种聊天方式最让你舒服？","你喜欢热闹还是安静？","什么事情最容易让你开心？","你希望别人怎么关心你？",
    "你觉得自己是什么性格？","你最看重朋友的什么品质？","你觉得信任是怎么建立的？",
    "你不开心时喜欢独处还是聊天？","你有什么特别想实现的愿望？","你觉得自己的最大优点是什么？",
    "你希望未来过怎样的生活？","你最不能接受哪种相处方式？","你遇到压力时通常怎么处理？","什么事情会让你觉得被尊重？",
    "你欣赏什么样的异性？","你更看重外貌还是性格？","你相信一见钟情吗？","你觉得两个人最重要的默契是什么？",
    "你喜欢怎样表达关心？","你认为理想的约会是什么样的？","你如何看待异地恋？",
    "你觉得怎样的相处才有安全感？","你认为两个人需要保留独立空间吗？","你觉得认识一个人最好的方式是什么？",
    "如果可以问我一个问题，你想问什么？","有什么是你希望我了解的？","你对我们目前的相处方式有什么建议？",
    "如果共同制定一个小目标，你想选什么？","你希望我们游戏时增加什么玩法？","有什么话题是你特别喜欢聊的？",
    "你最想体验哪一种心愿奖励？","你希望我以后少做什么事情？","你想和我分享什么有趣的经历？",
    "自由提出一个双方都愿意讨论的问题。"
)
internal val truthThemes=listOf("日常","兴趣","性格","相处","自由")

@Composable
private fun TopicPreset(spin:JSONObject,enabled:Boolean,propose:(String,JSONObject,String)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(-1) }
    val preset=spin.optInt("next_designated_question",-1)
    Text("下一次真心话 · 指定模式",fontWeight=FontWeight.Bold)
    Text(truthQuestions.getOrNull(preset)?.let{"当前指定：$it"} ?: "当前使用随机选题")
    Box {
        OutlinedButton(enabled=enabled,onClick={expanded=true},modifier=Modifier.fillMaxWidth()){
            Text(truthQuestions.getOrNull(selected) ?: "选择下一次指定题目")
        }
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false},modifier=Modifier.heightIn(max=360.dp)){
            truthQuestions.forEachIndexed { i,q -> DropdownMenuItem(text={Text(q)},onClick={selected=i;expanded=false}) }
        }
    }
    Button(enabled=enabled&&selected in truthQuestions.indices,onClick={
        propose("/spin/topic-preset",JSONObject().put("question",selected),"设置下一次真心话的指定选题邀请："+truthQuestions[selected])
    }){Text("保存指定题目")}
    OutlinedButton(enabled=enabled&&preset>=0,onClick={
        propose("/spin/topic-preset",JSONObject().put("question",JSONObject.NULL),"取消下次指定题目，恢复随机模式")
    }){Text("恢复随机")}
}
@Composable
internal fun SettlementSpinHeader(spin:JSONObject,admin:Boolean,enabled:Boolean,
                                  propose:(String,JSONObject,String)->Unit,showAdminControls:Boolean=true) {
    val fixedWheelAngle=remember { mutableFloatStateOf(0f) }
    val pending=spin.optInt("pending")
    val deferred=spin.optInt("deferred_points")
    Panel {
        Text("幸运结算转盘", style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        Text("每局一次 · 免费 · 无空奖", style = MaterialTheme.typography.labelLarge)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
            val largeText = LocalDensity.current.fontScale > 1.3f
            val sideBySide = landscape && maxWidth >= (if (largeText) 420.dp else 340.dp)
            val diameter = minOf(maxWidth, if (landscape) 138.dp else 158.dp)
            val wheel: @Composable () -> Unit = {
                WheelGraphic(settlementLabels, fixedWheelAngle, Modifier.size(diameter))
            }
            val details: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("$pending 次可开启", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text("随机获得1～10积分或真心话。双方都有提问机会，老板提问机会较多。",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (sideBySide) {
                Row(Modifier.align(Alignment.Center).widthIn(max = 510.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    wheel()
                    Column(Modifier.weight(1f)) { details() }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    details()
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { wheel() }
                }
            }
        }
        if(!admin) {
            Button(enabled=enabled&&pending>0,onClick={
                propose("/spin/claim",JSONObject(),"免费开启最早一局结算转盘；不扣积分。")
            },modifier=Modifier.fillMaxWidth()){Text("开启免费抽奖")}
        } else if(showAdminControls) { Text("由陪玩端开启抽奖；刷新可查看结果。"); TopicPreset(spin,enabled,propose) }
        else Text("管理员指定题目请在管理中心统一设置。")
        if(deferred>0) {
            Text("待发放积分：$deferred · 超过当日/当周额度的奖励保留。")
            if(!admin) OutlinedButton(enabled=enabled,onClick={
                propose("/spin/release",JSONObject(),"领取当前额度允许发放的已中奖积分。")
            }){Text("领取待发放积分")}
        }
        Text("转盘积分每日最多发放30分、每周150分，独立于单局30分的战绩额度。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SpinRecord(row:JSONObject,admin:Boolean,enabled:Boolean,
                        propose:(String,JSONObject,String)->Unit, previewTopic:((WheelOutcome)->Unit)? = null) {
    val id=row.optString("match_id")
    val kind=row.optString("kind")
    val state=row.optString("state")
    val asker=row.optString("asker")
    val question=row.optInt("question",-1)
    val suggestion=row.optInt("suggestion",-1)
    val assignedAsker=(asker=="admin"&&admin)||(asker=="player"&&!admin)
    Panel {
        if(kind=="points") {
            Text("幸运积分 +"+row.optInt("points"),fontWeight=FontWeight.Bold,
                style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.primary)
            Text("已入账 "+row.optInt("credited")+" 分")
            val remaining=row.optInt("points")-row.optInt("credited")
            if(remaining>0) Text("待发放 $remaining 分")
        } else {
            Text(if(asker=="admin") "真心话 · 老板提问" else "真心话 · 陪玩提问",fontWeight=FontWeight.Bold,
                style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.primary)
            Text(when(state){"completed"->"已结束";"skipped"->"已跳过";else->"自愿交流"})
            if(state=="revealed"&&id.matches(Regex("[A-Za-z0-9_-]{8,128}"))){
                val reversal=row.optString("reversal_state")
                val reverseCard=row.optString("reversal_card_id")
                if(reversal=="pending"){
                    Text("本轮提问权交换邀请")
                    if(admin) Button(enabled=enabled,onClick={
                        propose("/spin/$id/reverse",JSONObject().put("action","accept"),"双方同意交换本轮提问权，使用反转卡。")
                    }){Text("同意交换")}
                    TextButton(enabled=enabled,onClick={
                        propose("/spin/$id/reverse",JSONObject().put("action","decline"),"取消本轮交换，返还道具。")
                    }){Text(if(admin)"不交换" else "撤回邀请")}
                } else if(reversal=="accepted") Text("已交换本轮提问权")
                else if(!admin && question<0 && reverseCard.isNotBlank() && reversal.isBlank()){
                    OutlinedButton(enabled=enabled,onClick={
                        propose("/spin/$id/reverse",JSONObject().put("action","request").put("card_id",reverseCard),"邀请对方交换本轮提问权，对方同意才消耗卡片。")
                    }){Text("使用真心话反转卡")}
                }
                if(question in truthQuestions.indices) {
                    Surface(color = Color(0xFFF6F0F8), shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(if(row.optString("mode")=="designated") "管理员指定" else "随机选题",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(truthQuestions[question], style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                if (previewTopic != null && question in truthQuestions.indices) {
                    OutlinedButton(onClick = {
                        previewTopic(WheelOutcome(truthThemes, question / 10, truthQuestions[question],
                            "本地示例 · 第二轮选题", row.optString("mode") == "designated"))
                    }) { Text("预览第二轮选题") }
                }
                if(assignedAsker){
                    Button(enabled=enabled,onClick={
                        propose("/spin/$id/topic",JSONObject().put("designated",false).put("replace",question>=0),"开启真心话选题转盘")
                    },modifier=Modifier.fillMaxWidth()){Text(if(question<0)"开启第二轮转盘" else "换题")}
                    if(suggestion in truthQuestions.indices && question<0){
                        Text("管理员指定题目："+truthQuestions[suggestion])
                        OutlinedButton(enabled=enabled,onClick={
                            propose("/spin/$id/topic",JSONObject().put("designated",true),"接受指定题目："+truthQuestions[suggestion])
                        }){Text("接受指定题目")}
                    }
                } else if(question<0) Text("等待"+(if(asker=="admin")"老板" else "陪玩")+"开启第二轮转盘")
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button(enabled=enabled,onClick={
                        propose("/spin/$id/finish",JSONObject().put("completed",true),"结束双方自愿的真心话交流。")
                    }){Text("结束交流")}
                    OutlinedButton(enabled=enabled,onClick={
                        propose("/spin/$id/finish",JSONObject().put("completed",false),"免费跳过真心话，不影响积分。")
                    }){Text("结束互动")}
                }
            }
        }
        Text("对局："+id.takeLast(12),style=MaterialTheme.typography.bodySmall)
    }
}
