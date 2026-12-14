package top.jianpushibie.wishplanet

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val wheelColors=listOf(Color(0xFF9571B4),Color(0xFF82AF9A),Color(0xFF84A6C6),Color(0xFFD29AB5),Color(0xFFC9A66B),Color(0xFFAC90CB))

/** Visual animation of a confirmed server result, not a source of award randomness. */
internal data class WheelOutcome(val labels:List<String>,val index:Int,val title:String,val detail:String,val designated:Boolean=false)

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
            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                if(!result.designated) {
                    WheelGraphic(result.labels,rotation.value,Modifier.fillMaxWidth())
                    Text(result.labels.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                }
                Text(if(done)result.title else "转盘旋转中",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                if(done)Text(result.detail)
            }
        },confirmButton={Button(enabled=done,onClick=close){Text("完成")}})
}
