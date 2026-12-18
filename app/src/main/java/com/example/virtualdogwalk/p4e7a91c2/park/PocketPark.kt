// Generated with park.glb by tools/park/park_scene.py, coordinates in metres.
package com.example.virtualdogwalk.p4e7a91c2.park

object PocketPark {
    val gate = Vec(-6.25, 3.54)
    val spawn = Vec(-6.15, 1.28)
    val bounds = Rect(Vec(0.0,0.0),20.0,10.0)
    val paths = listOf(Rect(Vec(-.675,3.52),12.65,1.26),Rect(Vec(-6.25,4.575),1.5,.85))
    val fixtures = listOf(
        Fixture(Kind.DECK, Rect(Vec(-4.95, -1.52), 2.3, 1.6), 0.45, 0.0),
        Fixture(Kind.BENCH, Rect(Vec(-2.0, -4.25), 1.6, 0.52), 0.45, 0.0),
        Fixture(Kind.TABLE, Rect(Vec(6.5, 2.25), 2.0, 1.5), 0.75, 0.0),
        Fixture(Kind.LEG, Rect(Vec(5.66, 1.66), 0.111, 0.111), 0.7, 0.0),
        Fixture(Kind.LEG, Rect(Vec(5.66, 2.84), 0.111, 0.111), 0.7, 0.0),
        Fixture(Kind.LEG, Rect(Vec(7.34, 1.66), 0.111, 0.111), 0.7, 0.0),
        Fixture(Kind.LEG, Rect(Vec(7.34, 2.84), 0.111, 0.111), 0.7, 0.0),
        Fixture(Kind.PLANTER, Rect(Vec(7.5, -0.8), 2.0, 2.0), 0.4, 1.0),
        Fixture(Kind.HEDGE, Rect(Vec(5.5, -4.52), 3.0, 0.65), 0.76, 0.0),
        Fixture(Kind.HOUSE, Rect(Vec(-9.0, 1.5), 1.12, 1.13), 1.08, 0.0),
        Fixture(Kind.BOWL, Rect(Vec(-8.34, 2.08), 0.33, 0.33), 0.13, 0.165),
        Fixture(Kind.LAMP, Rect(Vec(-4.5, 4.6), 0.24, 0.24), 2.4, 0.12),
        Fixture(Kind.HEDGE, Rect(Vec(-8.7, -4.43), 0.97, 0.89), 0.66, 0.0),
        Fixture(Kind.HEDGE, Rect(Vec(-7.0, -4.46), 0.97, 0.89), 0.66, 0.0),
        Fixture(Kind.HEDGE, Rect(Vec(-4.7, -4.51), 0.97, 0.89), 0.66, 0.0),
        Fixture(Kind.HEDGE, Rect(Vec(-9.43, -1.87), 0.97, 0.89), 0.66, 0.0),
        Fixture(Kind.HEDGE, Rect(Vec(-9.46, 0.27), 0.97, 0.89), 0.66, 0.0),
        Fixture(Kind.HEDGE, Rect(Vec(-9.56, 3.35), 0.97, 0.89), 0.66, 0.0),
        Fixture(Kind.HEDGE, Rect(Vec(0.16, -4.45), 0.97, 0.89), 0.66, 0.0),
        Fixture(Kind.HEDGE, Rect(Vec(3.36, -4.56), 0.97, 0.89), 0.66, 0.0),
        Fixture(Kind.HEDGE, Rect(Vec(9.52, 1.8), 0.97, 0.89), 0.66, 0.0),
        Fixture(Kind.TREE, Rect(Vec(-8.5, -3.5), 0.52, 0.52), 4.0, 0.26),
        Fixture(Kind.TREE, Rect(Vec(8.0, -3.5), 0.52, 0.52), 4.0, 0.26),
        Fixture(Kind.TREE, Rect(Vec(1.5, -4.2), 0.52, 0.52), 4.0, 0.26),
    )
    fun map() = SurfaceMap(bounds, paths, fixtures)
}
