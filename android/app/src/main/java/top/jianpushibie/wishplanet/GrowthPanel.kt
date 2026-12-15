package top.jianpushibie.wishplanet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

private fun JSONArray?.growthRows(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

// All visual stages are derived from the server snapshot; this panel never mutates balances.
@Composable
internal fun GrowthPanel(growth: JSONObject, progress: JSONObject) {
    var section by remember { mutableIntStateOf(0) }
    val honor = progress.optJSONObject("honor") ?: JSONObject()
    val stats = progress.optJSONObject("stats") ?: JSONObject()
    val level = honor.optInt("level",1).coerceIn(1,10)
    val lifetime = stats.optInt("lifetime")
    val next = honor.optInt("next",12000)
    val wishes = remember(progress) { progress.optJSONArray("wishes").growthRows() }
    val achievements = remember(progress) { progress.optJSONArray("achievements").growthRows() }
    val collection = remember(progress) { progress.optJSONArray("collection").growthRows() }
    val prizeNames = remember(collection) { collection.associate { it.optString("id") to it.optString("name") } }
    val history = remember(growth) { growth.optJSONArray("events").growthRows() }
    val unlockedAchievementCount = remember(achievements) {
        achievements.count { it.optInt("progress")>=it.optInt("target") }
    }
    val unlockedAchievements = remember(achievements) {
        achievements.filter { it.optInt("progress")>=it.optInt("target") }.take(8)
    }
    val litCollectionCount = remember(collection) { collection.count { it.optBoolean("lit") } }

    Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("成长空间",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        Text("荣誉、心愿与纪念记录。成长展示不消耗积分，也不额外发放积分。",style=MaterialTheme.typography.bodySmall)
        TabRow(selectedTabIndex=section) {
            listOf("心愿树","心愿屋","纪念册").forEachIndexed { index,label ->
                Tab(selected=section==index,onClick={section=index},text={Text(label)})
            }
        }
        when(section) {
            0 -> {
                Card(shape=RoundedCornerShape(22.dp),colors=CardDefaults.cardColors(containerColor=Color(0xFFF1E8F5))) {
                    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("LV."+level+" · "+honor.optString("name"),fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium)
                        Canvas(Modifier.fillMaxWidth().height(190.dp).background(Color(0xFFF8F2F7),RoundedCornerShape(16.dp))) {
                            val cx=size.width/2f
                            val base=size.height*.9f
                            val top=size.height*.18f
                            drawLine(Color(0xFF8B6045),Offset(cx,base),Offset(cx,top+size.height*.22f),size.minDimension*.045f,cap=StrokeCap.Round)
                            for(i in 0 until level*2) {
                                val side=if(i%2==0)-1f else 1f
                                val row=i/2
                                val x=cx+side*(size.width*(.10f+row*.055f))
                                val y=top+size.height*(row*.065f)
                                drawLine(Color(0xFF8B6045),Offset(cx,y+size.height*.16f),Offset(x,y),size.minDimension*.018f,cap=StrokeCap.Round)
                                drawCircle(if(i%3==0) Color(0xFFB5C99A) else Color(0xFF86AD91),size.minDimension*(.055f+level*.002f),Offset(x,y))
                            }
                            drawCircle(Color(0xFFE4BD72),size.minDimension*.055f,Offset(cx,top+size.height*.22f))
                        }
                        Text("累计实际战绩积分："+lifetime)
                        if(next>0) {
                            LinearProgressIndicator(progress={(lifetime.toFloat()/next).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                            Text("距离下一荣誉等级："+(next-lifetime).coerceAtLeast(0)+"分",style=MaterialTheme.typography.bodySmall)
                        } else Text("已达到最高荣誉等级")
                        Text("消费不会降低永久荣誉等级。",style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
            1 -> {
                Card(shape=RoundedCornerShape(22.dp),colors=CardDefaults.cardColors(containerColor=Color(0xFFF1E8F5))) {
                    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Canvas(Modifier.fillMaxWidth().height(150.dp).background(Color(0xFFF8F2F7),RoundedCornerShape(16.dp))) {
                            val left=size.width*.28f; val top=size.height*.34f; val houseW=size.width*.44f; val houseH=size.height*.48f
                            drawRect(Color(0xFFE7D8C8),Offset(left,top),Size(houseW,houseH))
                            drawLine(Color(0xFF9B6B78),Offset(left-size.width*.035f,top+size.height*.04f),Offset(size.width*.5f,top-size.height*.25f),size.minDimension*.035f,cap=StrokeCap.Round)
                            drawLine(Color(0xFF9B6B78),Offset(size.width*.5f,top-size.height*.25f),Offset(left+houseW+size.width*.035f,top+size.height*.04f),size.minDimension*.035f,cap=StrokeCap.Round)
                            drawRect(Color(0xFF9A7B9E),Offset(size.width*.455f,top+houseH*.48f),Size(size.width*.09f,houseH*.52f))
                            drawRect(Color(0xFFB5C99A),Offset(left+houseW*.12f,top+houseH*.22f),Size(houseW*.2f,houseH*.2f))
                            drawRect(Color(0xFFB5C99A),Offset(left+houseW*.68f,top+houseH*.22f),Size(houseW*.2f,houseH*.2f))
                        }
                        Text("心愿屋",fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium)
                        Text("只陈列已经拥有的心愿、荣誉与图鉴；没有购买装饰或额外积分。")
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            listOf("荣誉","成就","图鉴").forEachIndexed { i,label ->
                                Card(colors=CardDefaults.cardColors(containerColor=Color.White)) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(label,style=MaterialTheme.typography.bodySmall)
                                        Text(when(i){0->"LV."+level;1->unlockedAchievementCount.toString();else->litCollectionCount.toString()},fontWeight=FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
                Text("我的三个心愿",fontWeight=FontWeight.Bold)
                if(wishes.isEmpty()) Text("还没有设置心愿，可在心愿页面选择短期、中期和长期目标。")
                wishes.forEach { wish ->
                    Card(colors=CardDefaults.cardColors(containerColor=Color.White),shape=RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                            Text(when(wish.optString("slot")){"short"->"短期心愿";"medium"->"中期心愿";else->"长期心愿"},fontWeight=FontWeight.Bold)
                            Text(wish.optJSONObject("prize")?.optString("name")?:"心愿")
                            LinearProgressIndicator(progress={(wish.optInt("progress")/100f).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                            val badges=wish.optJSONArray("badges").growthInts().joinToString(" / ")
                            Text("进度 "+wish.optInt("progress")+"% · 永久徽章 "+badges+"%",style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Text("已解锁成就",fontWeight=FontWeight.Bold)
                unlockedAchievements.forEach {
                    Text("✦ "+it.optString("title"),style=MaterialTheme.typography.bodySmall)
                }
                Text("已点亮图鉴："+litCollectionCount+" / "+collection.size,style=MaterialTheme.typography.bodySmall)
            }
            else -> {
                Text("纪念册 · 最近"+history.size+"条记录",fontWeight=FontWeight.Bold)
                if(history.isEmpty()) {
                    Text("完成对局、领取成就或获得奖品后，这里会留下纪念。")
                } else {
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max=560.dp),
                        verticalArrangement=Arrangement.spacedBy(8.dp)
                    ) {
                        items(history,key={it.optInt("id")}) { event -> GrowthEventCard(event,prizeNames) }
                    }
                }
            }
        }
    }
}


@Composable
private fun GrowthEventCard(event:JSONObject,prizeNames:Map<String,String>) {
    val type=event.optString("event_type")
    val payload=event.optJSONObject("payload")?:JSONObject()
    val title=when(type) {
        "match_settled"->"对局已记录";"honor_level_up"->"荣誉升级"
        "achievement_claimed"->"领取成就";"wish_changed"->"更新心愿"
        "prize_won"->"抽中奖品";"prize_fulfilled"->"奖品已兑现"
        "prize_declined"->"放弃兑奖";"card_received"->"获得道具"
        "rare_card_claimed"->"领取稀有道具";"contract_completed"->"完成契约"
        "challenge_completed"->"完成趣味挑战";"reward_task_completed"->"完成奖励任务"
        "vault_restored"->"恢复虚拟收藏";"truth_round_completed"->"完成真心话环节"
        "truth_reversal_accepted"->"双方同意交换提问权";else->"成长记录"
    }
    val detail=when(type) {
        "match_settled"->"淘汰 "+payload.optInt("kills")+" · 排名 "+payload.optInt("rank")+" · 入账 "+payload.optInt("earned")+"分"
        "honor_level_up"->"LV."+payload.optInt("level")+" · "+payload.optString("title")
        "achievement_claimed"->payload.optString("code")+" · +"+payload.optInt("points")+"分"
        "wish_changed"->(when(payload.optString("slot")){"short"->"短期";"medium"->"中期";else->"长期"})+" · "+(prizeNames[payload.optString("prize_id")]?:payload.optString("prize_id"))
        "prize_won","prize_fulfilled"->prizeNames[payload.optString("prize_id")]?:payload.optString("prize_id")
        "prize_declined"->"奖品："+(prizeNames[payload.optString("prize_id")]?:payload.optString("prize_id"))
        "card_received","rare_card_claimed"->"道具编号 "+payload.optInt("code")
        "contract_completed"->"契约等级 "+payload.optInt("tier")
        "challenge_completed"->"P"+payload.optInt("level")+" · 挑战编号 "+payload.optInt("task")
        "reward_task_completed"->"奖励任务等级 "+payload.optInt("tier")
        "vault_restored"->payload.optString("level")+" · "+payload.optString("title")
        else->""
    }
    Card(colors=CardDefaults.cardColors(containerColor=Color.White),shape=RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(title,fontWeight=FontWeight.Bold)
            if(detail.isNotBlank()) Text(detail)
            Text(event.optString("created_at"),style=MaterialTheme.typography.bodySmall,color=Color.Gray)
        }
    }
}

private fun JSONArray?.growthInts():List<Int> =
    if(this==null) emptyList() else (0 until length()).mapNotNull { optInt(it).takeIf { value->value>0 } }
