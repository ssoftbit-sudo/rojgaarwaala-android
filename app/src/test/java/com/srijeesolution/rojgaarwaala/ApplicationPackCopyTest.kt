package com.srijeesolution.rojgaarwaala

import com.srijeesolution.rojgaarwaala.data.remote.model.ApplicationPackDto
import com.srijeesolution.rojgaarwaala.utils.ApplicationPackCopy
import com.srijeesolution.rojgaarwaala.utils.ApplicationPaymentCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApplicationPackCopyTest {

  private val packs = listOf(
    ApplicationPackDto(1, 99, 5, 90),
    ApplicationPackDto(2, 299, 18, 90),
    ApplicationPackDto(3, 499, 35, 90),
  )

  @Test
  fun `bigger packs show how much cheaper one application is`() {
    assertNull(ApplicationPackCopy.saving(packs[0], packs))
    assertEquals(16, ApplicationPackCopy.saving(packs[1], packs))
    assertEquals(28, ApplicationPackCopy.saving(packs[2], packs))
    assertEquals("लगभग ₹20 का एक · 90 दिन चलेगा", ApplicationPackCopy.each(packs[0]))
  }

  @Test
  fun `an application from a pack is not shown as rupees`() {
    assertEquals("पैक से 1 लगा", ApplicationPaymentCopy.listBadge("paid", 1980, fromPack = true))
    assertEquals("1 आवेदन वापस मिला", ApplicationPaymentCopy.listBadge("paid", 1980, fromPack = true, packReturned = true))
    assertEquals("₹100 दिए", ApplicationPaymentCopy.listBadge("paid", 10000))
  }
}
