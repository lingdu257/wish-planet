package top.jianpushibie.wishplanet

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import android.graphics.Paint
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val wheelColors=listOf(Color(0xFF9571B4),Color(0xFF82AF9A),Color(0xFF84A6C6),Color(0xFFD29AB5),Color(0xFFC9A66B),Color(0xFFAC90CB))

/** Visual animation of a confirmed server result, not a source of award randomness. */
internal data class WheelOutcome(val labels:List<String>,val index:Int,val title:String,val detail:String,val designated:Boolean=false,val showLegend:Boolean=false)

@Composable
internal fun WheelGraphic(labels:List<String>,angle:Float,modifier:Modifier=Modifier) {
    val n=labels.size.coerceAtLeast(2)
    Canvas(modifier.aspectRatio(1f)) {
        val radius=size.minDimension*0.44f
        val c=center
        val start=-90f-180f/n
        drawCircle(Color(0xFFE6D8EF),radius+8.dp.toPx(),c)
        rotate(angle,c) {
            for(i in 0 until n) drawArc(wheelColors[i%wheelColors.size],start+i*360f/n,360f/n-1.2f,true,
                Offset(c.x-radius,c.y-radius),Size(radius*2,radius*2))
            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=android.graphics.Color.WHITE
                textAlign=Paint.Align.CENTER
                textSize=(radius * if(n>16) .085f else .13f).coerceAtLeast(9f)
                typeface=android.graphics.Typeface.DEFAULT_BOLD
            }
            for(i in labels.indices) {
                val a=Math.toRadians((-90f+i*360f/n).toDouble())
                val label=if(n>16)(i+1).toString() else labels[i].take(if(n<=6)6 else 3)
                val x=c.x+(radius*.69f*cos(a)).toFloat()
                val y=c.y+(radius*.69f*sin(a)).toFloat()-(paint.ascent()+paint.descent())/2f
                drawContext.canvas.nativeCanvas.drawText(label,x,y,paint)
            }
            drawCircle(Color.White,radius*.20f,c)
            drawCircle(Color(0xFFC9B3DB),radius*.11f,c)
        }
        val p=Path().apply{
            moveTo(c.x-10.dp.toPx(),c.y-radius-12.dp.toPx())
            lineTo(c.x+10.dp.toPx(),c.y-radius-12.dp.toPx())
            lineTo(c.x,c.y-radius+14.dp.toPx())
            close()
        }
        drawPath(p,Color(0xFF64467E))
    }
}

@Composable
internal fun WheelResultDialog(result:WheelOutcome,close:()->Unit) {
    val rotation=remember(result){Animatable(0f)}
    var done by remember(result){mutableStateOf(result.designated)}
    LaunchedEffect(result) {
        if(!result.designated) {
            val n=result.labels.size.coerceAtLeast(2)
            val stop=(360f-(result.index.coerceIn(0,n-1)*360f/n))%360f
            rotation.animateTo(360f*4+stop,tween(2400,easing=CubicBezierEasing(.14f,.58f,.12f,1f)))
            done=true
        }
    }
    AlertDialog(onDismissRequest={if(done)close()},title={Text(if(result.designated)"管理员指定" else "幸运转盘")},
        text={
            Column(Modifier.animateContentSize(tween(180)),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                if(!result.designated) {
                    WheelGraphic(result.labels,rotation.value,Modifier.fillMaxWidth())
                    if(result.showLegend) {
                        Text("编号对应奖项清单",fontWeight=FontWeight.Bold)
                        Column(Modifier.fillMaxWidth().heightIn(max=180.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement=Arrangement.spacedBy(3.dp)) {
                            result.labels.forEachIndexed { index,label ->
                                Text((index+1).toString()+". "+label,style=MaterialTheme.typography.bodySmall)
                            }
                        }
                    } else {
                        Text(if(result.labels.size<=12)result.labels.joinToString(" · ") else "共 "+result.labels.size+" 个选项",style=MaterialTheme.typography.bodySmall)
                    }
                    Text("动画仅展示服务器已确定的结果，不参与抽奖，也不代表概率。",style=MaterialTheme.typography.bodySmall)
                }
                Text(if(done)result.title else "转盘旋转中",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                if(done)Text(result.detail)
            }
        },confirmButton={Button(enabled=done,onClick=close){Text("完成")}})
}

internal val settlementLabels=listOf("真心话")+(1..10).map{"+$it"}

internal fun outcomeFor(path:String,body:org.json.JSONObject,result:org.json.JSONObject,
                        rules:org.json.JSONObject?):WheelOutcome? {
    if(path=="/spin/claim") {
        val truth=result.optString("kind")=="truth"
        val pts=result.optInt("points")
        return WheelOutcome(settlementLabels,if(truth)0 else pts,
            if(truth)"真心话 · "+(if(result.optString("asker")=="admin")"老板提问" else "陪玩提问") else "+$pts 积分",
            if(truth)"进入本局记录，开启第二轮选题转盘。" else "已入账 "+result.optInt("credited")+" 分")
    }
    if(path.startsWith("/spin/")&&path.endsWith("/topic")) {
        val q=result.optInt("question",-1)
        if(q !in truthQuestions.indices)return null
        return WheelOutcome(truthThemes,q/10,truthQuestions[q],
            if(result.optString("mode")=="designated")"指定题目" else "随机选题",result.optString("mode")=="designated")
    }
    if(path=="/draw/free"||path=="/draw/custom") {
        val prizeRows=rules?.optJSONArray("prizes")
        val byId=(0 until (prizeRows?.length()?:0)).mapNotNull { prizeRows?.optJSONObject(it) }
            .associateBy { it.optString("id") }
        val ids=if(path=="/draw/free") byId.keys.sorted() else {
            val selected=body.optJSONArray("prize_ids")
            (0 until (selected?.length()?:0)).mapNotNull { selected?.optString(it) }.sorted()
        }
        val labels=ids.mapNotNull { byId[it]?.optString("name") } + "未中"
        val prize=result.optJSONObject("prize")
        val prizeId=prize?.optString("id").orEmpty()
        val index=ids.indexOf(prizeId).takeIf { it>=0 } ?: labels.lastIndex
        val title=prize?.optString("name").orEmpty().ifBlank { "本次未中" }
        val detail=when {
            prize==null && path=="/draw/free" -> "未中奖 · 安慰积分 +"+result.optInt("comfort")+" · 连续未中 "+result.optInt("misses")+"/7"
            prize==null -> "本次未中，不扣除20战绩积分。"
            path=="/draw/custom" -> "获得兑换机会；确认兑换后扣除20战绩积分，也可以免费放弃。"
            result.optBoolean("pity") -> "连续未中保底触发，奖励订单已创建。"
            else -> "中奖订单已创建，可在订单页面查看进度。"
        }
        return WheelOutcome(labels.ifEmpty { listOf("奖励","未中") },index.coerceAtLeast(0),title,detail,showLegend=true)
    }
    if(path=="/wheel/recommend") {
        val list=result.optJSONArray("options") ?: return null
        val labels=(0 until list.length()).map{list.optJSONObject(it)?.optString("label").orEmpty()}
        val index=(0 until list.length()).firstOrNull{list.optJSONObject(it)?.optString("value")==result.optString("value")} ?: return null
        return WheelOutcome(labels,index,result.optString("label"),"推荐内容，确认后使用。",result.optString("mode")=="designated")
    }
    if(path=="/admin/game/offers") {
        val groups=rules?.optJSONArray("penalties") ?: return null
        val level=result.optInt("level",body.optInt("level",1))
        if(level !in 1..groups.length())return null
        val list=groups.optJSONArray(level-1) ?: return null
        val offset=(0 until level-1).sumOf{groups.optJSONArray(it)?.length()?:0}
        val index=result.optInt("task",-1)-offset
        if(index !in 0 until list.length())return null
        val labels=(0 until list.length()).map{list.optString(it)}
        return WheelOutcome(labels,index,labels[index],"自愿挑战邀请",body.has("task"))
    }
    return null
}
