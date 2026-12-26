package dfast.app.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The decision that 1.0.5.52 got wrong: after a person stops the sound, only a person may start it again.
 * Every automatic route is refused, and the routes are named so a new one cannot be added quietly.
 */
class PlayGateTest {
    @Test fun aStopRefusesEveryAutomaticRoute() {
        val automatic = PlayGate.Route.values().filter { !it.explicitUserAction }
        assertTrue("there must be automatic routes to refuse", automatic.isNotEmpty())
        for (r in automatic) assertFalse("$r must be refused after a stop", PlayGate.mayStart(stopped = true, route = r))
    }

    @Test fun aPersonCanAlwaysStartSoundAgain() {
        assertTrue(PlayGate.mayStart(stopped = true, route = PlayGate.Route.USER_PLAY))
        assertTrue(PlayGate.mayStart(stopped = false, route = PlayGate.Route.USER_PLAY))
    }

    @Test fun nothingIsRefusedWhenNobodyStopped() {
        for (r in PlayGate.Route.values()) assertTrue("$r must work when nothing was stopped", PlayGate.mayStart(stopped = false, route = r))
    }

    @Test fun theServiceActionsMapToTheRightRoutes() {
        assertFalse(PlayGate.routeOf("dfast.restore", false).explicitUserAction)
        assertFalse(PlayGate.routeOf(null, false).explicitUserAction)
        assertTrue(PlayGate.routeOf("dfast.toggle", false).explicitUserAction)
        assertTrue(PlayGate.routeOf("dfast.next", false).explicitUserAction)
        assertTrue(PlayGate.routeOf("dfast.prev", false).explicitUserAction)
    }

    /** The study's first hole: an automatic reopen carries exactly the extras a tap does, so the payload proves nothing. */
    @Test fun aStreamPayloadIsNotAUserAction() {
        assertFalse("a start with no user extra is automatic, whatever it carries", PlayGate.routeOf(null, false).explicitUserAction)
        assertTrue("only the extra a real action sets makes it a play", PlayGate.routeOf(null, true).explicitUserAction)
        assertFalse("a silent reopen after a stop must stay silent", PlayGate.mayStart(stopped = true, route = PlayGate.routeOf(null, false)))
    }
}
