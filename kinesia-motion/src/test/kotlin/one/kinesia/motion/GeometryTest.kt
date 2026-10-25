package one.kinesia.motion

import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GeometryTest {
    @Test fun rightAngle() {
        assertTrue(isClose(Geometry.angle(Point.ZERO, Point(1.0, 0.0), Point(0.0, 1.0)), 90.0))
    }

    @Test fun straightLine() {
        assertTrue(isClose(Geometry.angle(Point.ZERO, Point(-1.0, 0.0), Point(1.0, 0.0)), 180.0))
    }

    @Test fun zeroLengthHasNoAngle() {
        assertNull(Geometry.angle(Point.ZERO, Point.ZERO, Point(1.0, 0.0)))
    }

    @Test fun fromVerticalFollowsImageCoordinates() {
        assertTrue(isClose(Geometry.fromVertical(Point.ZERO, Point(0.0, 10.0)), 0.0))    // down
        assertTrue(isClose(Geometry.fromVertical(Point.ZERO, Point(10.0, 0.0)), 90.0))   // horizontal
        assertTrue(isClose(Geometry.fromVertical(Point.ZERO, Point(0.0, -10.0)), 180.0)) // up
    }

    @Test fun tiltIsMeasuredFromLevel() {
        assertTrue(isClose(Geometry.tilt(Point.ZERO, Point(10.0, 0.0)), 0.0))
        assertTrue(isClose(Geometry.tilt(Point.ZERO, Point(10.0, 10.0)), 45.0))
        assertTrue(isClose(Geometry.tilt(Point.ZERO, Point(0.0, 10.0)), 90.0))
    }
}
