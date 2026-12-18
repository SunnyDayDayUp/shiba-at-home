package com.example.virtualdogwalk.p4e7a91c2.park

import kotlin.math.*

data class Vec(val x: Double, val z: Double) {
    operator fun plus(b: Vec) = Vec(x+b.x,z+b.z)
    operator fun minus(b: Vec) = Vec(x-b.x,z-b.z)
    operator fun times(k: Double) = Vec(x*k,z*k)
    fun length() = hypot(x,z)
    fun distance(b: Vec) = (this-b).length()
    fun dir() = this * (1.0 / max(length(),1e-9))
    fun yaw() = atan2(x,z)
}

data class Rect(val center: Vec, val width: Double, val depth: Double) {
    val left = center.x-width/2
    val top = center.z-depth/2
    fun contains(p: Vec, margin: Double=0.0) =
        abs(p.x-center.x)<=width/2+margin && abs(p.z-center.z)<=depth/2+margin
    fun intersects(a: Vec, b: Vec, margin: Double): Boolean {
        // Continuous segment vs expanded rectangle, including corners.
        var lo=0.0
        var hi=1.0
        fun clip(value: Double, delta: Double, extent: Double): Boolean {
            if (abs(delta)<1e-10) return abs(value)<=extent
            val s=(-extent-value)/delta
            val t=(extent-value)/delta
            lo=max(lo,min(s,t))
            hi=min(hi,max(s,t))
            return lo<=hi
        }
        return clip(a.x-center.x,b.x-a.x,width*.5+margin) &&
               clip(a.z-center.z,b.z-a.z,depth*.5+margin)
    }
}
enum class Kind { DECK, BENCH, TABLE, LEG, PLANTER, TREE, LAMP, HEDGE, HOUSE, BOWL, WALL, SOFA, CHAIR, BED }
data class Fixture(val kind: Kind, val area: Rect, val height: Double, val radius: Double=0.0) {
    fun blocks(a: Vec,b: Vec,clearance: Double): Boolean {
        if (kind==Kind.TABLE && height-.05>=.60) return false // four legs are separate obstacles
        if (radius==0.0) return area.intersects(a,b,clearance)
        val d=b-a
        val q=area.center-a
        val t=((q.x*d.x+q.z*d.z)/max(1e-10,d.x*d.x+d.z*d.z)).coerceIn(0.0,1.0)
        return (a+d*t).distance(area.center)<=radius+clearance
    }
}

enum class Ground { GRASS, PATH, PLATFORM, FLOOR }
data class Landing(val top: Vec, val approach: Vec, val height: Double)
interface WalkSpace {
    val bounds: Rect
    val landing: Landing?
    fun clear(a: Vec, b: Vec=a, radius: Double=.36): Boolean
    fun ground(p: Vec): Ground
    fun clearThrow(a: Vec,b: Vec) = clear(a,b,.095)
}

/** Room-only geometry. The park keeps its circular collision model. */
internal interface IndoorSpace:WalkSpace {
    val scale:Double
    fun roomy(a:Vec,b:Vec=a):Boolean
    fun initialYaw(p:Vec):Double
    fun heading(p:Vec):Double?
    fun fits(p:Vec,yaw:Double):Boolean
    fun canTurn(p:Vec,yaw:Double,to:Double):Boolean
    fun ownerVisible(p:Vec,owner:Vec):Boolean
    fun canOffer(p:Vec,owner:Vec)=ownerVisible(p,owner)
    val recallDistance get()=max(.84,.68/scale)
    fun sweptPose(a:Vec,from:Double,b:Vec,to:Double):Boolean {
        val change=wrap(to-from)
        val steps=ceil((a.distance(b)+abs(change)*.19)*scale/.009).toInt().coerceAtLeast(1)
        return (1..steps).all { i->
            val t=i.toDouble()/steps
            fits(a+(b-a)*t,from+change*t)
        }
    }
}

class SurfaceMap(override val bounds: Rect, val paths: List<Rect>, val objects: List<Fixture>): WalkSpace {
    override fun clear(a: Vec,b: Vec,radius: Double): Boolean {
        if (!bounds.contains(a,-radius-.07) || !bounds.contains(b,-radius-.07)) return false
        return objects.none { it.blocks(a,b,radius) }
    }
    // A dog fits underneath the picnic table. The owner and a high throw do not.
    fun clearOwner(p:Vec)=clear(p) && objects.none { it.kind==Kind.TABLE && it.area.contains(p,.24) }
    override fun clearThrow(a:Vec,b:Vec)=clear(a,b,.095) &&
        objects.none { it.kind==Kind.TABLE && it.area.intersects(a,b,.095) }
    override fun ground(p: Vec) = when {
        paths.any { it.contains(p) } -> Ground.PATH
        objects.any { it.kind==Kind.DECK && it.area.contains(p) } -> Ground.PLATFORM
        else -> Ground.GRASS
    }
    override val landing = objects.firstOrNull { it.kind==Kind.DECK }?.let { deck ->
        val top=deck.area.center
        val start=top+Vec(0.0,deck.area.depth*.5+.72)
        if (DogSimulation.canMount(deck.height) && deck.area.width>=.95 && deck.area.depth in 1.0..1.8 &&
            bounds.contains(top,-.42) && clear(start) &&
            objects.none { it!==deck && it.blocks(start,top,.36) })
            Landing(top,start,deck.height) else null
    }
}

/** Fixed-resolution A* on each immutable environment snapshot. Shortcuts are swept, too. */
class Navigator(private val space: WalkSpace, private val step: Double=.25) {
    private val nx=ceil(space.bounds.width/step).toInt()
    private val nz=ceil(space.bounds.depth/step).toInt()
    private val cells by lazy { Array(nx*nz) { i ->
        Vec(space.bounds.left+(i%nx+.5)*step,space.bounds.top+(i/nx+.5)*step)
    } }
    private val free by lazy { BooleanArray(cells.size) { space.clear(cells[it]) } }
    fun nearest(p: Vec): Vec? {
        if (space.clear(p)) return p
        val i=closest(p,false)
        return if (i<0) null else cells[i]
    }
    private fun closest(p: Vec, visible: Boolean): Int {
        var best=Double.POSITIVE_INFINITY
        var result=-1
        for (i in cells.indices) if (free[i]) {
            val d=p.distance(cells[i])
            if (d<best && (!visible || space.clear(p,cells[i]))) { result=i;best=d }
        }
        return result
    }
    // Prefer space for a complete turn. Only squeeze through a corridor if
    // the roomier graph cannot connect the endpoints.
    private val wide by lazy {
        val room=space as IndoorSpace
        Navigator(object:WalkSpace by space {
            override fun clear(a:Vec,b:Vec,radius:Double)=room.roomy(a,b)
        },step)
    }
    fun route(a: Vec, goal: Vec, initialYaw:Double?=null): List<Vec>? {
        val room=space as? IndoorSpace
        if(room!=null && room.roomy(a) && room.roomy(goal)){
            wide.route(a,goal)?.let { return it }
        }
        fun turnOK(p:Vec,yaw:Double?,q:Vec)=room==null || yaw==null || p==q ||
            room.canTurn(p,yaw,(q-p).yaw())
        if (!space.clear(a) || !space.clear(goal)) return null
        if (space.clear(a,goal) && turnOK(a,initialYaw,goal)) return listOf(goal)
        val start=closest(a,true)
        val end=closest(goal,true)
        if (start<0 || end<0) return null
        val g=DoubleArray(cells.size){Double.POSITIVE_INFINITY}
        val parent=IntArray(cells.size){-1}
        val closed=BooleanArray(cells.size)
        val open=mutableSetOf(start)
        g[start]=0.0
        while(open.isNotEmpty()){
            val i=open.minBy { g[it]+cells[it].distance(cells[end]) }
            if(i==end) {
                val path=mutableListOf(goal)
                var n=i
                while(n!=-1) { path.add(cells[n]);n=parent[n] }
                path.reverse()
                val smoothed=mutableListOf<Vec>()
                var last=a
                var yaw=initialYaw
                var k=0
                while(k<path.size) {
                    var j=path.lastIndex
                    while(j>=k){
                        val q=path[j]
                        val angle=if(last==q)yaw else (q-last).yaw()
                        if(space.clear(last,q) && turnOK(last,yaw,q) &&
                            (j==path.lastIndex || turnOK(q,angle,path[j+1])))break
                        j--
                    }
                    if(j<k) return null
                    if(last!=path[j])yaw=(path[j]-last).yaw()
                    last=path[j];smoothed.add(last);k=j+1
                }
                return smoothed
            }
            open.remove(i);closed[i]=true
            for(dx in -1..1) for(dz in -1..1) {
                val x=i%nx+dx
                val z=i/nx+dz
                if (x !in 0 until nx || z !in 0 until nz) continue
                val j=z*nx+x
                if(!free[j] || closed[j]) continue
                val cost=g[i]+cells[i].distance(cells[j])
                if(cost<g[j] && space.clear(cells[i],cells[j])) {
                    if(room!=null){
                        val prior=if(parent[i]<0)a else cells[parent[i]]
                        val yaw=if(prior==cells[i])initialYaw else (cells[i]-prior).yaw()
                        if(!turnOK(cells[i],yaw,cells[j]))continue
                    }
                    g[j]=cost;parent[j]=i;open.add(j)
                }
            }
        }
        return null
    }
}
