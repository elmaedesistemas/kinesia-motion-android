package one.kinesia.motion

import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class LandmarkRefTest {
    @Test fun activeSideResolves() {
        val ref = LandmarkRef.of("elbow")
        assertEquals(Joint.LEFT_ELBOW, ref.joint(BodySide.LEFT))
        assertEquals(Joint.RIGHT_ELBOW, ref.joint(BodySide.RIGHT))
    }

    @Test fun oppositeSideResolves() {
        val ref = LandmarkRef.of("opposite.shoulder")
        assertEquals(Joint.LEFT_SHOULDER, ref.joint(BodySide.RIGHT))
        assertEquals(Joint.RIGHT_SHOULDER, ref.joint(BodySide.LEFT))
    }

    @Test fun midlineIgnoresSide() {
        val ref = LandmarkRef.of("neck")
        assertEquals(Joint.NECK, ref.joint(BodySide.LEFT))
        assertEquals(Joint.NECK, ref.joint(BodySide.RIGHT))
    }

    @Test fun invalidStringsAreRejected() {
        assertNull(LandmarkRef.parse("elbo"))
        assertNull(LandmarkRef.parse("other.elbow"))
        assertNull(LandmarkRef.parse("opposite.elbow.extra"))
        assertFailsWith<IllegalArgumentException> { LandmarkRef.of("elbo") }
    }

    @Test fun encodesAsAPlainString() {
        val text = Json.encodeToString(ListSerializer(LandmarkRef.serializer()), listOf(LandmarkRef.of("opposite.hip")))
        assertEquals("""["opposite.hip"]""", text)
    }

    @Test fun badJSONThrowsInsteadOfCrashing() {
        assertFailsWith<SerializationException> {
            Json.decodeFromString(ListSerializer(LandmarkRef.serializer()), """["elbo"]""")
        }
    }
}
