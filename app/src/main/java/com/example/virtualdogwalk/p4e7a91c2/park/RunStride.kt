package com.example.virtualdogwalk.p4e7a91c2.park

import kotlin.math.*

/** One touchdown clock for all paws. Phase zero belongs to the leading
 * forefoot. A phase offset changes *when* a paw lands, never its support
 * height. Ordinary running, roaming and returning use a diagonal trot. */
internal class RunStride {
    var cycle=.72; private set
    var weight=.0; private set
    var chase=.0; private set
    var brakingBias=.0; private set
    class Target(val flat:Vec,val height:Double,val flex:Double)
    private var hz=1.0

    fun advance(d:DogSimulation,dt:Double,walk:Double,walkHz:Double,omega:Double,trot:Double){
        val v=d.speed
        // Keep the turn planner ready for an abrupt reversal. It has its
        // own toe-off cues and must not reset the forward stride at speed.
        brakingBias=mix(brakingBias,ramp(2.075,2.63,v),1-exp(-dt*15))
        weight=if(d.task==Task.PERCH).0 else ramp(.72,1.24,v)*(1-ramp(1.5,3.0,abs(omega)))
        val aim=if(d.task==Task.FETCH || d.task==Task.SPRINT || (d.pursuing && v>2.30))1.0 else .0
        // A redirect at cruising speed changes the offsets over a stride.
        // At rest we can select the new pattern before the first step.
        val change=dt*walkHz
        chase=if(weight==.0)aim else chase+(aim-chase).coerceIn(-change,change)
        hz=walkHz+mix(.34,.08,chase)*trot+.37*ramp(2.78,3.9,v)
        cycle=if(weight==.0)walk else cycle+dt*hz
    }

    fun sample(home:Vec,front:Boolean,lead:Boolean,speed:Double,omega:Double):Target {
        // Trot LF+RH / RF+LH. The hind paw arrives just ahead of its
        // partner. Rotary gallop LH, RH, RF, LF for a left fore lead,
        // mirrored for a right fore lead.
        val trot=if(front){if(lead).0 else .5} else if(lead).486 else .986
        val fast=ramp(2.78,3.9,speed)
        val rotary=if(front){if(lead).0 else .746-.037*fast} else if(lead).34+.045*fast else .48+.083*fast
        val p=(cycle-mix(trot,rotary,chase)+1.0)%1.0
        val support=.492-.129*ramp(1.18,2.26,speed)+(if(front).014 else .0)
        val duty=mix(support,if(front).232-.020*fast else .197-.018*fast,chase)
        val step=speed/hz
        val u=((p-duty)/(1-duty)).coerceIn(.0,1.0)
        // Ground-relative velocity is zero in steady straight support.
        // Match the tangents at both ends of the recovery curve.
        val z=if(p<duty) step*(duty*.5-p) else
            step*(duty*(ease(u)-.5)-(1-duty)*u*(1-u)*(1-2*u))
        val high=max(.0,sin(PI*u))
        val fold=if(front)mix(.73,1.06,chase) else mix(.48,.45,chase)
        // The rear toes trail the hock through push-off, then fold under
        // the pelvis. The fore wrist stays flexed until the final reach.
        val trail=fast*chase*ramp(.0,.25,u)*(1-ramp(.27,.62,u))
        val flex=fold*high*ramp(if(front).80 else .73,.37,u)+(if(front).21 else .54)*trail
        val lift=if(front)mix(.063,.098,chase) else mix(.048,.060+.004*fast,chase)
        // Recover the hock behind the hip. By the time the rear paw
        // sweeps forward it is already descending, not folding into the flank.
        val recover=if(front)high else mix(high,max(.0,sin(PI*u.pow(.78))),chase)
        val vertical=max(lift*recover.pow(1.65),(if(front).054 else .070)*sin(flex)+.017*high)
        val extension=mix(.011,if(front).058+.030*fast else .025+.012*fast,chase)
        val centre=if(front)mix(.025,.023,chase) else .005-.024*trail
        val axial=home.z+centre+z-extension*high*high*sin(2*PI*u)
        val heading=(omega*(duty*.5-p+ease(u))/hz).coerceIn(-.17,.17)
        // Pass just outside the folding forepaw on the gathered stride.
        val wide=if(front).0 else .025*fast*sign(home.x)*ramp(.50,.79,u)*(1-ramp(.83,1.0,u))
        val paw=Vec(home.x+wide,axial).rot(heading)
        return Target(paw,vertical,flex)
    }
}
