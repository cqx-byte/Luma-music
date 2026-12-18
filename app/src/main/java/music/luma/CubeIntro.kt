package music.luma

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.*

private data class Point(val x:Float,val y:Float,val z:Float){
    operator fun plus(p:Point)=Point(x+p.x,y+p.y,z+p.z)
    operator fun times(k:Float)=Point(x*k,y*k,z*k)
    fun coord(axis:Int)=when(axis){0->x;1->y;else->z}
    fun rotate(axis:Int,a:Float):Point{
        val c=cos(a)
        val s=sin(a)
        return when(axis){
            0->Point(x,c*y-s*z,s*y+c*z)
            1->Point(c*x+s*z,y,c*z-s*x)
            else->Point(c*x-s*y,s*x+c*y,z)
        }
    }
    fun depth()=.63f*x+.46f*y+.63f*z
    fun screen()=Offset(.7071f*(x-z),.325f*(x+z)-.888f*y)
}
private val axes=listOf(Point(1f,0f,0f),Point(0f,1f,0f),Point(0f,0f,1f))
private data class Tile(val center:Point,val normal:Point,val u:Point,val v:Point,val color:Color)
private val solved=buildList{
    val colors=listOf(0xffdd3974,0xfffff9fc,0xffff8cb5,0xffac2056,0xffffbaa9,0xffec6498)
    for(face in 0..5){
        val n=axes[face%3]*(if(face<3)1f else -1f)
        val u=axes[(face+1)%3]
        val v=axes[(face+2)%3]
        for(i in -1..1)for(j in -1..1)
            add(Tile(n*1.5f+u*i.toFloat()+v*j.toFloat(),n,u,v,Color(colors[face])))
    }
}
private data class Turn(val axis:Int,val side:Int,val direction:Int){
    fun apply(t:Tile,f:Float):Tile{
        if(t.center.coord(axis)*side<.75f)return t
        fun spin(p:Point)=p.rotate(axis,f*direction*1.5707963f)
        return Tile(spin(t.center),spin(t.normal),spin(t.u),spin(t.v),t.color)
    }
}
private val moves=listOf(Turn(1,1,1),Turn(0,1,-1),Turn(2,1,1),Turn(1,-1,-1))
// Precompute legal quarter turns, then unwind them in reverse order on a 2D canvas.
private val stages=moves.runningFold(solved){tiles,m->tiles.map{m.apply(it,1f)}}
private fun tilesAt(ms:Float):List<Tile>{
    val elapsed=((ms-180f)/345f).coerceIn(0f,moves.size.toFloat())
    val index=moves.lastIndex-elapsed.toInt()
    if(index<0)return solved
    val f=FastOutSlowInEasing.transform(elapsed%1f)
    val turn=moves[index]
    val (rotating,fixed)=stages[index+1].partition{it.center.coord(turn.axis)*turn.side>.75f}
    val n=axes[turn.axis]
    val u=axes[(turn.axis+1)%3]
    val v=axes[(turn.axis+2)%3]
    // Cover the exposed cut between the moving layer and the rest of the cube.
    val cut=buildList{
        for(i in -1..1)for(j in -1..1){
            val pos=n*(.5f*turn.side)+u*i.toFloat()+v*j.toFloat()
            val angle=if(turn.side<0)-f*turn.direction*1.5707963f else 0f
            add(Tile(pos.rotate(turn.axis,angle),n,u.rotate(turn.axis,angle),v.rotate(turn.axis,angle),Color(0xffb3426c)))
        }
    }
    val moving=rotating.map{turn.apply(it,-f)}
    return if(turn.side>0)fixed+cut+moving else moving+cut+fixed
}

@Composable fun CubeIntro(){
    val clock=remember{Animatable(0f)}
    var finished by remember{mutableStateOf(false)}
    if(finished)return
    LaunchedEffect(Unit){
        clock.animateTo(2240f,tween(2240,easing=LinearEasing))
        finished=true
    }
    Box(Modifier.fillMaxSize().graphicsLayer{
        alpha=1f-FastOutSlowInEasing.transform(((clock.value-1810f)/430f).coerceIn(0f,1f))
    }.pointerInput(Unit){awaitPointerEventScope{while(true)awaitPointerEvent().changes.forEach{it.consume()}}}){
        PinkFlow(Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()){
            val ms=clock.value
            val unit=min(30.dp.toPx(),size.minDimension/8f)
            val lift=sin(ms*.0036f)
            val anchor=center+Offset(0f,unit*lift*.16f)
            val shadow=center+Offset(0f,unit*3.18f)
            val radius=unit*(1.65f+lift*.1f)
            val paint=Paint()
            drawContext.canvas.apply{
                save()
                translate(shadow.x,shadow.y)
                scale(1f,.17f)
                drawCircle(Offset.Zero,radius,paint.apply{
                    shader=RadialGradientShader(Offset.Zero,radius,listOf(Color(0x40b9225a),Color(0x00b9225a)))
                })
                restore()
            }
            val path=Path()
            for(tile in tilesAt(ms).filter{it.normal.depth()>0}){
                val mid=anchor+tile.center.screen()*unit
                val u=tile.u.screen()*unit
                val v=tile.v.screen()*unit
                fun face(r:Float,corner:Float,color:Color){
                    val corners=listOf(mid-u*r-v*r,mid+u*r-v*r,mid+u*r+v*r,mid-u*r+v*r)
                    path.reset()
                    for(i in 0..3){
                        val a=corners[i]
                        val b=a+(corners[(i+3)%4]-a)*corner
                        val c=a+(corners[(i+1)%4]-a)*corner
                        if(i==0)path.moveTo(b.x,b.y) else path.lineTo(b.x,b.y)
                        path.quadraticTo(a.x,a.y,c.x,c.y)
                    }
                    path.close()
                    drawPath(path,color)
                }
                face(.512f,.08f,Color(0xffbc527b))
                face(.462f,.18f,tile.color)
                face(.418f,.15f,lerp(tile.color,Color.White,.12f))
            }
        }
    }
}
