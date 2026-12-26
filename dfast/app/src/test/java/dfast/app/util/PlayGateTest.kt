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
        assertTrue(PlayGate.Route.ofAction("dfast.restore").explicitUserAction.not())
        assertTrue(PlayGate.Route.ofAction(null).explicitUserAction.not())
        assertTrue(PlayGate.Route.ofAction("dfast.toggle").explicitUserAction)
        assertTrue(PlayGate.Route.ofAction("dfast.next").explicitUserAction)
        assertTrue(PlayGate.Route.ofAction("dfast.prev").explicitUserAction)
    }
}
