package com.example.virtualdogwalk.p4e7a91c2.room

import com.example.virtualdogwalk.p4e7a91c2.park.*
import kotlin.math.*

internal enum class Surface(val title:String?=null) {
    FLOOR, SOLID, UNKNOWN, IGNORE, SEAM, TABLE("桌面"), SOFA("沙发"), BED("床面"), CHAIR("椅面"), FLAT("水平台面")
}
internal class Patch(val vertices:Array<P3>,val indices:IntArray,val labels:Array<Surface>){
    inline fun triangles(visit:(P3,P3,P3,Surface)->Unit){
        for(k in 2 until indices.size step 3){
            val i=indices[k-2];val j=indices[k-1];val l=indices[k]
            val a=vertices.getOrNull(i)?:continue
            val b=vertices.getOrNull(j)?:continue
            val c=vertices.getOrNull(l)?:continue
            if(!a.finite() || !b.finite() || !c.finite())continue
            val x=labels.getOrNull(i)?:Surface.UNKNOWN
            val y=labels.getOrNull(j)?:Surface.UNKNOWN
            val z=labels.getOrNull(l)?:Surface.UNKNOWN
            val kind=when{
                x.title!=null && y==x && z==x -> x
                // A seam between furniture and unlabelled mesh can still
                // qualify under the stricter geometry-only test below.
                x.title!=null && (y==x && z==Surface.UNKNOWN || z==x && y==Surface.UNKNOWN) -> Surface.SEAM
                y.title!=null && z==y && x==Surface.UNKNOWN -> Surface.SEAM
                x.title!=null || y.title!=null || z.title!=null -> Surface.SOLID
                x==Surface.SOLID || y==Surface.SOLID || z==Surface.SOLID -> Surface.SOLID
                x==Surface.IGNORE && y==x && z==x -> Surface.IGNORE
                x==Surface.FLOOR || y==Surface.FLOOR || z==Surface.FLOOR -> Surface.FLOOR
                else -> Surface.UNKNOWN
            }
            visit(a,b,c,kind)
        }
    }
    fun P3.finite()=x.isFinite() && y.isFinite() && z.isFinite()
}

// Cells start unknown. Only a measured, near-horizontal floor can open one.
// Obstacles have priority over floor patches, independent of arrival order.
private fun requiredCells(radius:Double,cell:Double)=ceil(radius/cell-1e-9).toInt()+1

internal enum class DogSize(val title:String,val percent:Int){
    POCKET("口袋",20), MINI("迷你",40), SMALL("小型",65), STANDARD("原大",100);
    val scale=percent/100.0
    val cell=when(percent){20->.02;40->.03;65->.04;else->.05}
    val sideCm=((2*requiredCells(.36*scale,cell)-1)*cell*100).roundToInt()
    fun stage(v:Vec)=v*scale
    fun simulation(v:Vec)=v*(1.0/scale)
}

internal class RoomFloor private constructor(
    override val bounds:Rect, val level:Double, private val clearance:IntArray,
    val floorCells:Int,val blockedCells:Int,val cell:Double,private val n:Int,val furniture:Furniture,
    private val history:ByteArray,val retained:Int,val landmarks:List<Fixture>
):WalkSpace {
    override val landing:Landing?=null
    override fun ground(p:Vec)=Ground.FLOOR
    private fun index(x:Double,z:Double):Int{
        if(!x.isFinite() || !z.isFinite())return -1
        val col=floor((x-bounds.left)/cell).toInt()
        val row=floor((z-bounds.top)/cell).toInt()
        return if(col in 0 until n && row in 0 until n)row*n+col else -1
    }
    private fun center(i:Int)=Vec(bounds.left+(i%n+.5)*cell,bounds.top+(i/n+.5)*cell)
    override fun clear(a:Vec,b:Vec,radius:Double):Boolean{
        // Visit every crossed grid cell, including both sides of a corner.
        // Fixed-distance samples can skip a short clip through a table corner.
        var k=index(a.x,a.z)
        val end=index(b.x,b.z)
        val need=requiredCells(radius,cell)
        if(k<0 || end<0 || clearance[k]<need || clearance[end]<need)return false
        if(k==end)return true
        val dx=b.x-a.x;val dz=b.z-a.z
        val sx=if(dx>0)1 else -1
        val sz=if(dz>0)n else -n
        val tx=if(dx==.0)Double.POSITIVE_INFINITY else cell/abs(dx)
        val tz=if(dz==.0)Double.POSITIVE_INFINITY else cell/abs(dz)
        var x=if(dx==.0)tx else (bounds.left+(k%n+if(dx>0)1 else 0)*cell-a.x)/dx
        var z=if(dz==.0)tz else (bounds.top+(k/n+if(dz>0)1 else 0)*cell-a.z)/dz
        while(k!=end){
            val across=k%n!=end%n
            val down=k/n!=end/n
            if(across && down && abs(x-z)<1e-9 &&
                (clearance[k+sx]<need || clearance[k+sz]<need))return false
            if(across && (!down || x<z)){k+=sx;x+=tx}
            else {k+=sz;z+=tz}
            if(clearance[k]<need)return false
        }
        return true
    }
    override fun clearThrow(a:Vec,b:Vec)=clear(a,b,.18)
    // Return only the owner's connected component. Unknown cells and furniture
    // cannot serve as bridges. A missing patch directly under the HMD is common.
    private fun connected(owner:Vec,size:DogSize):IntArray {
        val need=requiredCells(.17*size.scale,cell)
        var start=-1
        var nearest=Double.POSITIVE_INFINITY
        for(i in clearance.indices)if(clearance[i]>=need){
            val d=center(i).distance(owner)
            if(d<nearest){start=i;nearest=d}
        }
        if(start<0)return IntArray(0)
        val seen=BooleanArray(clearance.size)
        val queue=IntArray(floorCells)
        val offsets=intArrayOf(-1,1,-n,n)
        var head=0;var end=1
        queue[0]=start;seen[start]=true
        while(head<end){
            val k=queue[head++]
            for(offset in offsets){
                val j=k+offset
                if(!seen[j] && clearance[j]>=need){seen[j]=true;queue[end++]=j}
            }
        }
        return queue.copyOf(end)
    }

    fun spawn(owner:Vec,facing:Vec,size:DogSize=DogSize.STANDARD):Vec?{
        val target=owner+facing*max(.8,1.65*size.scale)
        val area=forDog(size)
        val roomy=requiredCells(.36*size.scale,cell)
        var best=Double.POSITIVE_INFINITY
        var point:Vec?=null
        for(i in connected(owner,size)){
            val p=center(i)
            if(p.distance(owner) !in max(.38,.65*size.scale)..4.75)continue
            val cost=p.distance(target)-min(.60,clearance[i]*cell)*.45+
                (if(clearance[i]<roomy).65 else .0)
            if(cost<best && area.clear(size.simulation(p))){point=p;best=cost}
        }
        return point
    }

    // The stage stays in metres. Only navigation and gait use full-size dog units.
    // The normal square dilation rounds out by up to a cell on each side.
    // On a tight rescan, intersect the oriented footprint with the actual
    // occupied/unknown grid squares before freezing the dog in place.
    private fun footprint(p:Vec,axis:Vec,length:Double,width:Double):Boolean{
        val x=abs(axis.x);val z=abs(axis.z)
        val dx=x*length+z*width;val dz=z*length+x*width
        val first=index(p.x-dx,p.z-dz);val last=index(p.x+dx,p.z+dz)
        if(first<0 || last<0)return false
        val margin=cell*.5*(x+z)
        for(j in first/n..last/n)for(i in first%n..last%n){
            val k=j*n+i
            if(clearance[k]>0)continue
            val d=center(k)-p
            if(abs(d.x*axis.x+d.z*axis.z)<length+margin &&
                abs(d.z*axis.x-d.x*axis.z)<width+margin)return false
        }
        return true
    }
    fun forDog(size:DogSize):IndoorSpace {
        val floor=this
        var left=n;var top=n;var right=0;var bottom=0
        val need=requiredCells(.17*size.scale,cell)
        for(i in clearance.indices)if(clearance[i]>=need){
            left=min(left,i%n);right=max(right,i%n)
            top=min(top,i/n);bottom=max(bottom,i/n)
        }
        val a=if(left<=right)center(top*n+left) else bounds.center
        val b=if(left<=right)center(bottom*n+right) else a
        return object:IndoorSpace {
            override val scale=size.scale
            override val bounds=Rect(size.simulation((a+b)*.5),
                (b.x-a.x+cell)/scale,(b.z-a.z+cell)/scale)
            override val landing:Landing?=null
            override fun ground(p:Vec)=Ground.FLOOR
            private fun swept(a:Vec,b:Vec,r:Double)=
                floor.clear(size.stage(a),size.stage(b),r*scale)
            // The chest and hips are wider than the ends. Keep the full
            // longitudinal clearance without demanding square corners at
            // the nose. Both rectangles sweep over measured cells only.
            private fun body(mid:Vec,axis:Vec,travel:Double):Boolean{
                val center=size.stage(mid)
                return floor.footprint(center,axis,(.285+travel)*scale,.15*scale) &&
                    floor.footprint(center,axis,(.36+travel)*scale,.095*scale)
            }
            override fun roomy(a:Vec,b:Vec)=swept(a,b,.36)
            override fun fits(p:Vec,yaw:Double):Boolean {
                val axis=face(yaw)*.19
                return swept(p-axis,p+axis,.17) ||
                    (swept(p,p,.0) && body(p,face(yaw),.0))
            }
            override fun initialYaw(p:Vec):Double {
                if(roomy(p))return .0
                // Prefer a way out when the initial patch has no turning circle.
                var best=heading(p)?:.0
                var longest=.0
                for(i in 0..15){
                    val yaw=i*PI/8
                    if(!fits(p,yaw))continue
                    for(j in 1..12){
                        val length=j*.12
                        if(!clear(p,p+face(yaw)*length))break
                        if(length>longest){best=yaw;longest=length}
                    }
                }
                return best
            }
            override fun heading(p:Vec):Double?{
                if(swept(p,p,.36))return .0
                if(!swept(p,p,.0))return null
                for(i in 0..7)if(fits(p,i*PI/8))return i*PI/8
                return null
            }
            override fun clear(a:Vec,b:Vec,radius:Double):Boolean{
                if(radius!=.36)return swept(a,b,radius)
                if(a.distance(b)<1e-9)return heading(a)!=null
                val axis=(b-a).dir()*.19
                return swept(a-axis,b+axis,.17) ||
                    (swept(a,b,.0) && body((a+b)*.5,(b-a).dir(),a.distance(b)*.5))
            }
            override fun clearThrow(a:Vec,b:Vec)=swept(a,b,.18)
            override fun canTurn(p:Vec,yaw:Double,to:Double):Boolean{
                if(swept(p,p,.36))return true
                val angle=wrap(to-yaw)
                val steps=ceil(abs(angle)*.19*scale/(.45*cell)).toInt().coerceAtLeast(1)
                return (0..steps).all { fits(p,yaw+angle*it/steps) }
            }
            override fun canOffer(p:Vec,owner:Vec):Boolean{
                if(ownerVisible(p,owner))return true
                // The dog stops on measured floor. The person may be seated
                // above unmeshed floor. Test the last reach separately.
                val end=owner+(p-owner).dir()*min(.55/scale,p.distance(owner))
                return swept(p,end,.0) && furniture.unobstructed(size.stage(end),size.stage(owner),.18)
            }
            override fun ownerVisible(p:Vec,owner:Vec):Boolean{
                if(swept(p,owner,.0))return true
                // The HMD often occludes its own floor projection. Permit only
                // the last 25 cm to be missing, never a wall or the dog's path.
                val stop=owner+(p-owner).dir()*min(.25/scale,p.distance(owner))
                return swept(p,stop,.0) && furniture.unobstructed(size.stage(stop),size.stage(owner))
            }
        }
    }

    companion object {
        fun build(patches:List<Patch>,origin:Vec,size:DogSize=DogSize.STANDARD,previous:RoomFloor?=null):RoomFloor {
            val cell=size.cell
            // Snap the map to a global cell lattice, independent of where the user looks.
            val n=2*ceil(7.0/cell).toInt()
            val bounds=Rect(Vec(round(origin.x/cell)*cell,round(origin.z/cell)*cell),n*cell,n*cell)
            val bins=DoubleArray(41)
            // Heights in stage metres. Vote by projected area, not vertex density.
            for(p in patches)p.triangles { a,b,c,label ->
                if(label!=Surface.FLOOR)return@triangles
                val h=(a.y+b.y+c.y)/3
                if(abs(h)>.5 || maxOf(a.y,b.y,c.y)-minOf(a.y,b.y,c.y)>.14)return@triangles
                bins[20+(h*40).roundToInt()]+=abs((b.x-a.x)*(c.z-a.z)-(c.x-a.x)*(b.z-a.z))
            }
            val best=bins.indices.maxBy { bins[it] }
            val y=if(bins[best]>.05)(best-20)*.025 else .0
            val furniture=Furniture(bounds,n,cell)
            val cells=ByteArray(n*n)
            fun mark(i:Int,j:Int,floor:Boolean){
                if(i !in 1 until n-1 || j !in 1 until n-1)return
                val k=j*n+i
                if(!floor)cells[k]=-1 else if(cells[k].toInt()==0)cells[k]=1
            }
            fun edge(a:P3,b:P3,hi:Double){
                val count=(max(abs(a.x-b.x),abs(a.z-b.z))*2/cell).toInt().coerceIn(1,1024)+1
                for(step in 0..count){
                    val f=step.toDouble()/count
                    val i=floor((a.x+(b.x-a.x)*f-bounds.left)/cell).toInt()
                    val j=floor((a.z+(b.z-a.z)*f-bounds.top)/cell).toInt()
                    mark(i,j,false)
                    furniture.record(i,j,hi)
                }
            }
            for(p in patches)p.triangles { a,b,c,label ->
                if(label==Surface.IGNORE)return@triangles
                val lo=minOf(a.y,b.y,c.y)-y; val hi=maxOf(a.y,b.y,c.y)-y
                if(hi<-.08 || lo>1.40)return@triangles
                val ax=(a.x-bounds.left)/cell;val az=(a.z-bounds.top)/cell
                val bx=(b.x-bounds.left)/cell;val bz=(b.z-bounds.top)/cell
                val cx=(c.x-bounds.left)/cell;val cz=(c.z-bounds.top)/cell
                val det=(bx-ax)*(cz-az)-(bz-az)*(cx-ax)
                val ground=label.title==null && label!=Surface.SEAM && label!=Surface.SOLID && lo>=-.075 && hi<.075 &&
                    (label==Surface.FLOOR || (hi-lo<.04 && abs(det)>.001 && max(abs(hi),abs(lo))<.046))
                if(!ground && hi<.065 && label!=Surface.SOLID && label!=Surface.SEAM)return@triangles
                // Wall projections can collapse to a line, including a table leg.
                if(!ground){edge(a,b,hi);edge(b,c,hi);edge(c,a,hi)}
                if(abs(det)<1e-8)return@triangles
                val normal=(b-a).cross(c-a).unit()
                val candidate=when {
                    label.title!=null && abs(normal.y)>.975 && hi-lo<.07 -> label
                    // Some headsets label a level tabletop as UNKNOWN. Require a
                    // flat patch and the same full support/route tests as labelled tops.
                    (label==Surface.UNKNOWN || label==Surface.SEAM) && lo>=.12 && hi<.60 &&
                        abs(normal.y)>.994 && hi-lo<.035 -> Surface.FLAT
                    else -> null
                }
                for(j in max(1,minOf(az,bz,cz).toInt())..min(n-2,maxOf(az,bz,cz).toInt())){
                    for(i in max(1,minOf(ax,bx,cx).toInt())..min(n-2,maxOf(ax,bx,cx).toInt())){
                        val u=((i+.5-ax)*(cz-az)-(j+.5-az)*(cx-ax))/det
                        val v=((bx-ax)*(j+.5-az)-(bz-az)*(i+.5-ax))/det
                        if(u>=-1e-7 && v>=-1e-7 && u+v<=1.0000001){
                            mark(i,j,ground)
                            if(!ground)furniture.record(i,j,hi,candidate,a.y+u*(b.y-a.y)+v*(c.y-a.y)-y)
                        }
                    }
                }
            }
            // 1 = newly measured, 2 = measured twice, negative = missing
            // scans since confirmation. Reproject by stage cell, never by gaze.
            val history=ByteArray(cells.size){ if(cells[it]>0)1 else 0 }
            var retained=0
            var landmarks=emptyList<Fixture>()
            if(previous!=null && previous.cell==cell && abs(previous.level-y)<.035 && cells.any{it>0}){
                val dx=((bounds.left-previous.bounds.left)/cell).roundToInt()
                val dz=((bounds.top-previous.bounds.top)/cell).roundToInt()
                landmarks=furniture.landmarks(previous.furniture,dx,dz,size)
                val reach=ceil(.18/cell).toInt()
                for(j in max(1,1-dz)..min(n-2,n-2-dz))for(i in max(1,1-dx)..min(n-2,n-2-dx)){
                    val k=j*n+i;val old=k+dz*n+dx
                    if(furniture.restore(k,previous.furniture,old)){
                        cells[k]=-1;history[k]=0
                    }
                    if(cells[k]<0)continue
                    val age=previous.history[old].toInt()
                    if(age==0)continue
                    if(cells[k]>0){history[k]=2;continue}
                    if(age==1 || age<=-3)continue
                    // Only bridge a local dropout next to current measurements.
                    for(step in 1..reach){
                        if(i>=step && history[k-step]>0 || i+step<n && history[k+step]>0 ||
                            j>=step && history[k-step*n]>0 || j+step<n && history[k+step*n]>0){
                            history[k]=if(age==2)(-1).toByte() else (age-1).toByte()
                            cells[k]=1;retained++
                            break
                        }
                    }
                }
            }
            val distance=IntArray(cells.size){ if(cells[it]>0)n else 0 }
            for(k in n+1 until distance.size-n-1)if(distance[k]>0)
                distance[k]=1+minOf(distance[k-1],distance[k-n-1],distance[k-n],distance[k-n+1])
            for(k in distance.size-n-2 downTo n+1)if(distance[k]>0)
                distance[k]=min(distance[k],1+minOf(distance[k+1],distance[k+n-1],distance[k+n],distance[k+n+1]))
            return RoomFloor(bounds,y,distance,cells.count{ it>0 },cells.count{ it<0 },cell,n,furniture,history,retained,landmarks)
        }
    }
}
