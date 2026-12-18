package com.example.virtualdogwalk.p4e7a91c2.park

import kotlin.math.*

internal fun ease(t:Double):Double {
    val x=t.coerceIn(0.0,1.0)
    return x*x*(3-2*x)
}
internal fun ramp(a:Double,b:Double,t:Double)=ease((t-a)/(b-a))
internal fun mix(a:Double,b:Double,k:Double)=a+(b-a)*k
internal fun wrap(a:Double)=atan2(sin(a),cos(a))
internal fun Vec.rot(a:Double)=Vec(x*cos(a)+z*sin(a),z*cos(a)-x*sin(a))
internal fun face(a:Double)=Vec(sin(a),cos(a))

internal data class P3(val x:Double=0.0,val y:Double=0.0,val z:Double=0.0) {
    operator fun plus(v:P3)=P3(x+v.x,y+v.y,z+v.z)
    operator fun minus(v:P3)=P3(x-v.x,y-v.y,z-v.z)
    operator fun times(t:Double)=P3(x*t,y*t,z*t)
    fun dot(v:P3)=x*v.x+y*v.y+z*v.z
    fun length()=sqrt(dot(this))
    fun unit()=this*(1.0/max(1e-10,length()))
    fun cross(v:P3)=P3(y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x)
    fun flat()=Vec(x,z)
}
internal data class Q(val x:Double=0.0,val y:Double=0.0,val z:Double=0.0,val w:Double=1.0) {
    fun inverse()=Q(-x,-y,-z,w)
    fun unit():Q {
        val f=1/sqrt(x*x+y*y+z*z+w*w)
        return Q(x*f,y*f,z*f,w*f)
    }
    operator fun times(q:Q)=Q(w*q.x+x*q.w+y*q.z-z*q.y,
        w*q.y-x*q.z+y*q.w+z*q.x,w*q.z+x*q.y-y*q.x+z*q.w,w*q.w-x*q.x-y*q.y-z*q.z)
    operator fun times(v:P3):P3 {
        val a=P3(x,y,z)
        val b=a.cross(v)*2.0
        return v+b*w+a.cross(b)
    }
}
internal fun pitch(r:Double)=Q(sin(r*.5),0.0,0.0,cos(r*.5))
internal fun turn(r:Double)=Q(0.0,sin(r*.5),0.0,cos(r*.5))
internal fun roll(r:Double)=Q(0.0,0.0,sin(r*.5),cos(r*.5))
internal fun align(from:P3,to:P3):Q {
    val a=from.unit();val b=to.unit()
    val c=a.cross(b)
    return Q(c.x,c.y,c.z,1+a.dot(b)).unit()
}
internal class Bind(val name:String,val parent:Int,val offset:P3,val q:Q)
internal val jointNames=shibaBind.map { it.name }

/** Bind-space forward kinematics, with parent-relative output for both skinners. */
internal class ShibaPose {
    private val n=shibaBind.size
    val packed=DoubleArray(n*7)
    val rest=Array(n){P3()}
    val pos=Array(n){P3()}
    val delta=Array(n){Q()}
    private val bindRot=Array(n){Q()}
    private val orientation=Array(n){Q()}
    init {
        for((j,b) in shibaBind.withIndex()){
            val p=b.parent
            rest[j]=if(p<0)b.offset else rest[p]+bindRot[p]*b.offset
            bindRot[j]=(if(p<0)b.q else bindRot[p]*b.q).unit()
            put(j,Q())
        }
    }
    fun follow(j:Int):P3 {
        val p=shibaBind[j].parent
        return if(p<0)rest[j] else pos[p]+delta[p]*(rest[j]-rest[p])
    }
    fun put(j:Int,r:Q,point:P3=follow(j)){
        pos[j]=point
        delta[j]=r
        val p=shibaBind[j].parent
        orientation[j]=r*bindRot[j]
        val inv=if(p<0) Q() else orientation[p].inverse()
        val v=if(p<0)point else inv*(point-pos[p])
        val q=inv*orientation[j]
        val k=j*7
        packed[k]=v.x;packed[k+1]=v.y;packed[k+2]=v.z
        packed[k+3]=q.x;packed[k+4]=q.y;packed[k+5]=q.z;packed[k+6]=q.w
    }
    // The measured lip/teeth contact point is rigid in head space. Retract
    // the tongue behind the ball independently of the mandibular hinge.
    val socket get()=pos[6]+delta[6]*(P3(.0,.3897,.3505)-rest[6])

    fun leg(first:Int,front:Boolean,paw:P3,foot:Q,lateral:Double,resting:Double=.0) {
        val end=first+2
        val sole=P3(rest[end+1].x,0.0,rest[end+1].z)
        val heel=if(front)foot else foot*pitch(-.88*resting)
        // Fold the hock about the pad while keeping the toes flat.
        val wrist=paw+foot*(rest[end+1]-sole)+heel*(rest[end]-rest[end+1])
        val upper=rest[first+1]-rest[first]
        val lower=rest[end]-rest[first+1]
        val a=upper.length();val b=lower.length()
        if(front){
            // Glide the shoulder blade with the reaching paw, then absorb
            // the remaining extension at the scapula, not the toes.
            val offset=(wrist.z-rest[end].z).coerceIn(-.165,.165)*(1-1.04*resting)
            val base=follow(first-1)+P3(.0,.0,.29*offset)
            val scapula=delta[3]*pitch(-offset*1.7)
            put(first-1,scapula,base)
            val d=wrist-follow(first)
            val extra=(d.length()-a-b+.003).coerceIn(.0,.053)
            if(extra>0)put(first-1,scapula,base+d.unit()*extra)
        }
        val start=follow(first)
        val line=wrist-start
        val dist=line.length().coerceIn(abs(a-b)+.001,a+b-.0006)
        val axis=line.unit()
        val bend=P3((.11+(if(front).015 else .18)*resting)*lateral,if(front).0 else -.17*resting,if(front)-1.0 else 1.0)
        val pole=(bend-axis*bend.dot(axis)).unit()
        val u=(a*a-b*b+dist*dist)/(2*dist)
        val knee=start+axis*u+pole*sqrt(max(.0,a*a-u*u))
        put(first,align(upper,knee-start),start)
        put(first+1,align(lower,start+axis*dist-knee),knee)
        put(end,heel,start+axis*dist)
        put(end+1,foot)
    }
}
