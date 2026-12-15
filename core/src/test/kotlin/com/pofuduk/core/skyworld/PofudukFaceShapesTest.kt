package com.pofuduk.core.skyworld

import com.pofuduk.core.skyworld.PofudukFaceShapes as Face
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PofudukFaceShapesTest {
    private class Piece(val name: String, val mesh: CloudMesh, val anchor: FacePoint)

    private val allPieces: List<Piece>
        get() {
            val glasses = Face.sunglasses()
            val pieces = mutableListOf(
                Piece("brows", Face.brows(), Face.browCentre),
                Piece("cheeks", Face.cheeks(14.5f, 9f, 0.008f), Face.mouthCentre),
                Piece("lenses", glasses.lenses, Face.glassesCentre),
                Piece("bridge", glasses.bridge, Face.glassesCentre),
                Piece("lens glints", glasses.glints, Face.glassesCentre),
            )
            for (centre in Face.eyeCentres) {
                pieces += Piece("eye", Face.eye(centre), centre)
                pieces += Piece("wide eye", Face.eye(centre, size = 1.18f), centre)
                pieces += Piece("shut eye", Face.eye(centre, open = 0.12f), centre)
                pieces += Piece("eye glints", Face.glints(centre), centre)
                pieces += Piece("happy eye", Face.happyEye(centre), centre)
            }
            val mouths = listOf(
                Face.Mouth.Smile, Face.Mouth.Frown, Face.Mouth.Flat, Face.Mouth.Oh, Face.Mouth.BigSmile,
                Face.Mouth.Talking(0), Face.Mouth.Talking(3),
            )
            for (mouth in mouths) {
                pieces += Piece("lips $mouth", Face.lips(mouth), Face.mouthCentre)
                Face.tongue(mouth)?.let { pieces += Piece("tongue $mouth", it, Face.mouthCentre) }
            }
            return pieces
        }

    @Test
    fun everyPieceFacesTheCameraInFrontOfTheBody() {
        for (piece in allPieces) {
            assertTrue(piece.mesh.triangleCount > 0, piece.name)
            assertTrue(piece.mesh.windingMatchesNormals, piece.name)
            val origin = Face.surface(piece.anchor)
            for (position in piece.mesh.positions) {
                val world = position + origin
                val skin = PofudukCloudShape.frontZ(world.x, world.y)
                assertNotNull(skin, "${piece.name} hangs off the body")
                assertTrue(world.z > skin + 0.004f, piece.name)
            }
        }
    }

    @Test
    fun theGlintsStayOnTopOfTheEyeHoweverHeLooks() {
        for (centre in Face.eyeCentres) {
            val origin = Face.surface(centre)
            val glints = Face.glints(centre)
            for (open in listOf(0.75f, 1f)) {
                for (lookX in listOf(-1f, 0f, 1f)) {
                    for (lookY in listOf(-1f, 0f, 1f)) {
                        val shift = Face.glintShift(lookX, lookY, open)
                        for (position in glints.positions) {
                            val world = origin + shift + SkyVec3(position.x, position.y * open, position.z)
                            val skin = PofudukCloudShape.frontZ(world.x, world.y) ?: 0f
                            assertTrue(world.z > skin + 0.008f, "open $open, look $lookX $lookY")
                        }
                    }
                }
            }
        }
    }

    @Test
    fun theClipsWearTheFlatFaces() {
        fun pose(clip: PofudukAnimation) = PofudukPoseSampler.pose(clip, 0.1)
        assertEquals(Face.Mouth.Smile, Face.mouth(pose(PofudukAnimation.IDLE)))
        assertFalse(Face.hasHappyEyes(pose(PofudukAnimation.IDLE)))
        assertEquals(Face.Mouth.BigSmile, Face.mouth(pose(PofudukAnimation.EXCITED)))
        assertTrue(Face.hasHappyEyes(pose(PofudukAnimation.EXCITED)))
        assertEquals(Face.Mouth.BigSmile, Face.mouth(pose(PofudukAnimation.HAPPY)))
        assertTrue(Face.hasHappyEyes(pose(PofudukAnimation.HAPPY)))
        assertEquals(Face.Mouth.Frown, Face.mouth(pose(PofudukAnimation.SAD)))
        assertTrue(Face.hasWorriedBrows(pose(PofudukAnimation.SAD)))
        assertEquals(Face.Mouth.Oh, Face.mouth(pose(PofudukAnimation.SURPRISED)))
        assertTrue(Face.hasWideEyes(pose(PofudukAnimation.SURPRISED)))
        assertEquals(Face.Mouth.Flat, Face.mouth(pose(PofudukAnimation.THINKING)))
    }

    @Test
    fun talkingOpensTheMouthWithTheVoice() {
        val loud = PofudukPoseSampler.pose(PofudukAnimation.TALKING, 0.0, speechEnergy = 1.0)
        val soft = PofudukPoseSampler.pose(PofudukAnimation.TALKING, 0.0, speechEnergy = 0.4)
        assertEquals(Face.Mouth.Talking(3), Face.mouth(loud))
        assertEquals(Face.Mouth.Talking(1), Face.mouth(soft))
    }
}
