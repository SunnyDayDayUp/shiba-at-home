package com.example.virtualdogwalk.p4e7a91c2.park

import kotlin.math.*

/** Two supported pivots, with a short hesitation between them.
 * Integrate the smooth speed ramps so each turn ends at exactly 2π. */
internal object Tricks {
    private fun revolution(t:Double):Double {
        val x=t.coerceIn(.0,1.96)
        fun integral(u:Double):Double {
            val v=u/.38
            return .38*v*v*v*(1-.5*v)
        }
        val travel=when {
            x<.38 -> integral(x)
            x>1.58 -> 1.58-integral(1.96-x)
            else -> x-.19
        }
        return 2*PI*travel/1.58
    }
    fun angle(t:Double)=revolution(t-.36)+revolution(t-2.48)

    private fun pulse(t:Double,a:Double,b:Double,c:Double)=ramp(a,b,t)*(1-ramp(b,c,t))
    fun chase(t:Double)=ramp(.0,.44,t)*(1-ramp(4.36,4.93,t))
    fun snap(t:Double)=pulse(t,1.74,2.16,2.43)+pulse(t,3.84,4.25,4.55)
    fun inhale(t:Double)=pulse(t,.04,.63,.82)
    fun sneeze(t:Double)=pulse(t,.66,.84,1.10)+.46*pulse(t,1.13,1.26,1.53)
}
