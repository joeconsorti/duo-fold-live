package org.duofold.live

import org.junit.Assert.*
import org.junit.Test

class DuoServiceCheckTest {
    private val app = "org.duofold.live"
    private val cloud = "$app.cloud2.physical.test"
    private val main = "$app/.StandaloneService"
    private val test = "$cloud/$app.StandaloneService"

    @Test fun bothInEitherOrderAndFullComponentNames() {
        assertEquals("Duo Fold Cloud Test 2", DuoServiceCheck.other(app, sequenceOf(main,test)))
        assertEquals("Duo Fold Cloud Test 2", DuoServiceCheck.other(app, sequenceOf(test,"$app/$app.StandaloneService")))
        assertEquals("Duo Fold Live", DuoServiceCheck.other(cloud, sequenceOf(main,test)))
    }
    @Test fun onlyOneOrNeitherDoesNotWarn() {
        for (ids in listOf(emptyList(),listOf(main),listOf(test),listOf(main,main),listOf(test,test)))
            assertNull(DuoServiceCheck.other(app, ids.asSequence()))
    }
    @Test fun unrelatedOrMalformedComponentsCannotTriggerWarning() {
        assertNull(DuoServiceCheck.other(app, sequenceOf(main,"","$test.extra","$cloud/.SomethingElse",
            "$cloud.fake/$app.StandaloneService","$cloud/other.StandaloneService",cloud)))
        assertNull(DuoServiceCheck.other("unknown", sequenceOf(main,test)))
    }
    @Test fun olderCloudBuildAndPublicAreAlsoDetected() {
        assertEquals("Duo Fold V2 Cloud Test", DuoServiceCheck.other(app,
            sequenceOf("$app.cloud.physical.test/$app.StandaloneService",main)))
    }
}
