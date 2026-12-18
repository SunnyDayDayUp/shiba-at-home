package com.example.virtualdogwalk.p4e7a91c2.room

import com.example.virtualdogwalk.p4e7a91c2.park.*
import kotlin.math.*

internal data class TableTop(val kind:Surface,val height:Double)
internal data class JumpSite(val kind:Surface,val top:Vec,val approach:Vec,val height:Double){
    fun attach(space:IndoorSpace,size:DogSize):IndoorSpace{
        val site=this
        return object:IndoorSpace by space {
            override val landing=Landing(size.simulation(site.top),size.simulation(site.approach),site.height/size.scale)
        }
    }
}

/** Independent of the floor mask. A tabletop never opens a walkable floor cell. */
internal class Furniture(private val bounds:Rect,private val n:Int,private val cell:Double){
    private val kind=ByteArray(n*n)
    private val support=ShortArray(n*n)
    private val highest=ShortArray(n*n)
    private val restored=BooleanArray(n*n)
    // Bridge a missing interior sample for one update only. Both sides must
    // still be measured at this height. Never extend the rim or hide clutter.
    fun restore(k:Int,old:Furniture,prev:Int):Boolean{
        val h=old.support[prev].toInt()
        if(h==0 || old.restored[prev] || support[k].toInt()!=0 ||
            highest[k]>h+35 || old.highest[prev]>h+35)return false
        fun matches(at:Int)=!restored[at] && abs(support[at]-h)<=25
        if(!(matches(k-1) && matches(k+1) || matches(k-n) && matches(k+n)))return false
        support[k]=old.support[prev];kind[k]=old.kind[prev]
        highest[k]=maxOf(highest[k],support[k]);restored[k]=true
        return true
    }
    // Group only measured, consistently labelled surfaces on the scan thread.
    // These rectangles are interests for the planner, never navigation geometry.
    fun landmarks(old:Furniture,dx:Int,dz:Int,size:DogSize):List<Fixture>{
        val cells=ByteArray(support.size)
        for(j in max(1,1-dz)..min(n-2,n-2-dz))for(i in max(1,1-dx)..min(n-2,n-2-dx)){
            val k=j*n+i
            if(support[k]<=0 || restored[k])continue
            val prev=k+dz*n+dx
            if(old.restored[prev] || old.kind[prev]!=kind[k] || abs(old.support[prev]-support[k])>35)continue
            if(kind[k].toInt()!=Surface.FLAT.ordinal)cells[k]=kind[k]
        }
        val result=mutableListOf<Fixture>()
        val queue=IntArray(cells.size)
        val offsets=intArrayOf(-n,-1,1,n)
        for(start in cells.indices){
            val label=cells[start]
            if(label.toInt()==0)continue
            val type=when(Surface.entries[label.toInt()]){
                Surface.TABLE -> Kind.TABLE
                Surface.SOFA -> Kind.SOFA
                Surface.CHAIR -> Kind.CHAIR
                Surface.BED -> Kind.BED
                else -> continue
            }
            var head=0;var end=1
            var left=n;var right=0;var top=n;var bottom=0
            queue[0]=start;cells[start]=0
            while(head<end){
                val k=queue[head++]
                left=min(left,k%n);right=max(right,k%n)
                top=min(top,k/n);bottom=max(bottom,k/n)
                for(offset in offsets){
                    val next=k+offset
                    if(cells[next]==label && abs(support[k]-support[next])<=45){
                        queue[end++]=next;cells[next]=0
                    }
                }
            }
            if(end*cell*cell<.035 || (min(right-left,bottom-top)+1)*cell<.12)continue
            val center=Vec(bounds.left+(left+right+1)*cell*.5,bounds.top+(top+bottom+1)*cell*.5)
            val area=Rect(size.simulation(center),(right-left+1)*cell/size.scale,(bottom-top+1)*cell/size.scale)
            result+=Fixture(type,area,support[start]*.001/size.scale)
        }
        return result
    }
    private fun index(p:Vec):Int{
        val x=floor((p.x-bounds.left)/cell).toInt()
        val z=floor((p.z-bounds.top)/cell).toInt()
        return if(x in 0 until n && z in 0 until n)z*n+x else -1
    }
    fun record(i:Int,j:Int,hi:Double,label:Surface?=null,height:Double=.0){
        if(i !in 0 until n || j !in 0 until n)return
        val k=j*n+i
        val mm=(hi*1000).roundToInt().coerceIn(0,3000)
        if(mm>highest[k])highest[k]=mm.toShort()
        if(label?.title!=null && height in .10..1.12 &&
            (height*1000>support[k]+2 || abs(height*1000-support[k])<=2 && label!=Surface.FLAT)){
            support[k]=(height*1000).roundToInt().toShort()
            kind[k]=label.ordinal.toByte()
        }
    }
    // The ball may pass above an object. Unknown floor under the arc is
    // different from a wall. Both endpoints and the dog's path are checked separately.
    fun clearArc(a:Vec,b:Vec,height:Double,duration:Double,radius:Double):Boolean{
        val delta=b-a
        val steps=ceil(delta.length()/(cell*.45)).toInt().coerceAtLeast(1)
        val side=Vec(-delta.z,delta.x).dir()*radius
        for(i in 0..steps){
            val t=i.toDouble()/steps
            val base=height*(1-t)+4.905*duration*duration*t*(1-t)
            val point=a+delta*t
            for(j in -1..1){
                val k=index(point+side*j.toDouble())
                if(k<0 || highest[k]>0 && highest[k]*.001>=base)return false
            }
        }
        return true
    }
    fun at(p:Vec):TableTop?{
        val i=index(p)
        if(i<0 || support[i].toInt()==0)return null
        return TableTop(Surface.entries[kind[i].toInt()],support[i]*.001)
    }
    fun handSurface(p:Vec):TableTop? {
        at(p)?.let { return it }
        // At the near rim the palm centre may be just outside the plane.
        for(d in 1..2)for(i in 0..7)at(p+face(i*PI/4)*(.035*d))?.let { return it }
        return null
    }
    private fun measured(k:Int,top:TableTop)=k>=0 && support[k]>0 &&
        (kind[k].toInt()==top.kind.ordinal || kind[k].toInt()==Surface.FLAT.ordinal || top.kind==Surface.FLAT) &&
        abs(support[k]*.001-top.height)<=.033 && highest[k]*.001<=top.height+.043

    // Mixed semantic triangles at the seam of two mesh pieces can lose
    // their label. Accept only a coplanar measurement bracketed on both
    // sides. A real opening, rim, or object sticking up remains blocked.
    private fun supported(k:Int,top:TableTop):Boolean{
        if(measured(k,top))return true
        if(k<n || k>=support.size-n || k%n==0 || k%n==n-1 ||
            support[k]>0 || abs(highest[k]*.001-top.height)>.025)return false
        return measured(k-1,top) && measured(k+1,top) || measured(k-n,top) && measured(k+n,top)
    }
    private fun supported(p:Vec,top:TableTop)=supported(index(p),top)
    private fun pad(p:Vec,top:TableTop,size:DogSize,search:Search?=null):Boolean{
        // The indoor pivot keeps the root fixed. The four paw joints
        // sweep 0.264 m at full size. Keep extra pad margin, while checking
        // the wider body envelope for objects above the tabletop.
        val paws=.30*size.scale
        val body=.36*size.scale
        val x=(p.x-bounds.left)/cell
        val z=(p.z-bounds.top)/cell
        val steps=ceil(body/cell).toInt()+1
        for(j in z.toInt()-steps..z.toInt()+steps)for(i in x.toInt()-steps..x.toInt()+steps){
            val dx=max(.0,abs(i+.5-x)-.5)*cell
            val dz=max(.0,abs(j+.5-z)-.5)*cell
            val d2=dx*dx+dz*dz
            if(d2>=body*body)continue
            if(i !in 0 until n || j !in 0 until n)return false
            val k=j*n+i
            if(highest[k]*.001>top.height+.043){
                if(search!=null)search.clutter++
                return false
            }
            if(d2<paws*paws && !supported(k,top)){
                if(search!=null)search.gaps++
                return false
            }
        }
        return true
    }
    fun hasPad(p:Vec,top:TableTop,size:DogSize):Boolean{
        if(pad(p,top,size))return true
        for(k in 0..7)if(pad(p+face(k*PI/4)*(.31*size.scale),top,size))return true
        return false
    }
    fun unobstructed(a:Vec,b:Vec,above:Double=.0):Boolean{
        val steps=ceil(a.distance(b)/(cell*.45)).toInt().coerceAtLeast(1)
        return (0..steps).all {
            val k=index(a+(b-a)*(it.toDouble()/steps))
            k>=0 && highest[k]*.001<=above
        }
    }
    private fun lane(site:JumpSite,size:DogSize,space:IndoorSpace):Boolean{
        val stance=size.simulation(site.approach)
        if(!space.fits(stance,(site.top-site.approach).yaw()))return false
        val line=site.approach-site.top
        val side=Vec(line.z,-line.x).dir()
        val top=TableTop(site.kind,site.height)
        val steps=ceil(line.length()/(cell*.5)).toInt()
        val half=ceil(.16*size.scale/cell).toInt()
        for(i in 0..steps)for(j in -half..half){
            val p=site.top+line*(i.toDouble()/steps)+side*(cell*j)
            val k=index(p)
            if(k<0 || highest[k]*.001>site.height+.043)return false
            // A small edge band is occupied by the table's vertical sides.
            if(!supported(p,top) && !space.clear(size.simulation(p),radius=.0)){
                val edge=line.dir()*(1.6*cell)
                if(highest[k]<50 || !supported(p-edge,top))return false
            }
        }
        return true
    }
    fun valid(site:JumpSite,size:DogSize,space:IndoorSpace)=
        pad(site.top,TableTop(site.kind,site.height),size) && lane(site,size,space)

    class Search {
        var gaps=0
        var clutter=0
        var pads=0
        var edges=0
        var lanes=0
        var stable=0
        var routes=0
        val reason get()=when{
            pads==0 && clutter>gaps -> "落点有凸起，请移开桌面物品或换一侧拍"
            pads==0 -> "台面支撑不足，请扫桌面和边缘，或换 40% 体型"
            edges==0 -> "没找到台面边缘，请靠近边缘拍"
            lanes==0 -> "边缘到起跳处不通，请扫一下桌旁地面"
            stable==0 -> "两次扫描的台面或起跳区不一致，请再扫一次"
            else -> "小柴走不到起跳处或转不开身"
        }
        override fun toString()="gaps=$gaps clutter=$clutter pads=$pads edges=$edges lanes=$lanes stable=$stable routes=$routes"
    }
    fun choose(point:Vec,top:TableTop,size:DogSize,space:IndoorSpace,dog:DogSimulation,
        search:Search=Search(),confirmed:(JumpSite)->Boolean={true}):JumpSite?{
        val dogAt=size.stage(dog.position)
        val nav=Navigator(space,max(.14,.055/size.scale))
        // Sample cell boundaries and centres. Coarse radial rays used to
        // skip the only usable centre on a narrow or off-axis coffee table.
        val x=round((point.x-bounds.left)/cell)
        val z=round((point.z-bounds.top)/cell)
        val range=ceil(.50/cell).toInt()
        val candidates=mutableListOf<Vec>()
        candidates.add(point)
        val offsets=doubleArrayOf(.0,.5)
        for(i in -range..range)for(j in -range..range)for(bias in offsets){
            val p=Vec(bounds.left+(x+i+bias)*cell,bounds.top+(z+j+bias)*cell)
            if(p.distance(point)<=.50 && supported(p,top))candidates.add(p)
        }
        candidates.sortBy { it.distance(point) }
        for(center in candidates){
            if(!pad(center,top,size,search))continue
            val offset=center-point
            val count=ceil(offset.length()/(.6*cell)).toInt().coerceAtLeast(1)
            if((1..count).any{ !supported(point+offset*(it.toDouble()/count),top) &&
                (supported(point,top) || offset.length()*it/count>.07) })continue
            search.pads++
            for(j in 0..15){
                val axis=face((dogAt-center).yaw()+((j+1)/2)*(if(j%2==0)1 else -1)*PI/8)
                var d=.30*size.scale
                while(d<.88*size.scale && supported(center+axis*d,top))d+=cell*.5
                if(d>=.88*size.scale)continue
                search.edges++
                for(extra in listOf(1.4,.55,2.6)){
                    val approach=center+axis*(d+.37*size.scale+extra*cell)
                    val site=JumpSite(top.kind,center,approach,top.height)
                    if(!lane(site,size,space))continue
                    search.lanes++
                    if(!confirmed(site))continue
                    search.stable++
                    val goal=size.simulation(approach)
                    if(++search.routes>24)return null
                    val route=nav.route(dog.position,goal,dog.yaw)?:continue
                    val prev=route.getOrNull(route.lastIndex-1)?:dog.position
                    val yaw=if(prev.distance(goal)<.001)dog.yaw else (goal-prev).yaw()
                    if(space.canTurn(goal,yaw,(center-approach).yaw()))return site
                }
            }
        }
        return null
    }
}
