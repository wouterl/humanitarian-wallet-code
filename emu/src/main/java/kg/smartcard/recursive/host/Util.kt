@file:OptIn(
  ExperimentalStdlibApi::class,
  ExperimentalStdlibApi::class,
  ExperimentalStdlibApi::class,
  ExperimentalStdlibApi::class, ExperimentalStdlibApi::class
)

package kg.smartcard.recursive.host

import com.licel.jcardsim.smartcardio.CardSimulator
import com.licel.jcardsim.smartcardio.CardTerminalSimulator
import com.licel.jcardsim.utils.AIDUtil
import javacard.framework.AID
import javacard.framework.Applet
import test.oram.recursive.Errno
import test.oram.recursive.CardInstructions
import java.nio.ByteBuffer
import java.security.Security
import javax.smartcardio.CardChannel
import javax.smartcardio.CardTerminals
import javax.smartcardio.ResponseAPDU
import javax.smartcardio.TerminalFactory
import kotlin.experimental.and


fun AID.toHexString(): String {
  val buf = ByteArray(5)
  this.getBytes(buf, 0)
  return buf.toHexString(HexFormat.UpperCase)
}


/**
 * Get a [CardChannel] from the emulator.
 *
 * This card will behave mostly like a read card but the security
 * profiles and implementations will still need to be tested on
 * physical cards.
 */
fun <T : Applet> getEmulatorCardChannel(aidString: String, applet: Class<T>): CardChannel {
  val card = CardSimulator()

  // install our applet to the card under the given AID
  val aid = AIDUtil.create(aidString)
  val actualAid = card.installApplet(aid, applet)

  if (aid != actualAid)
    throw Exception("inconsistent aid: requested ${aid.toHexString()}, actual ${actualAid.toHexString()}")

  // add our simulator into the list of smartcard providers
  if (Security.getProvider("CardTerminalSimulator") == null)
    Security.addProvider(CardTerminalSimulator.SecurityProvider())

  // acquire the card from the simulator terminal via the standard java pipeline
  val factory = TerminalFactory.getInstance("CardTerminalSimulator", null)
  val cardTerminals = factory.terminals()
  val terminal = cardTerminals.getTerminal("jCardSim.Terminal")
  assert(terminal != null)

  // finally, connect to card and use its basic channel (aka. default channel)
  // note that this will cause the card to reset, so all items allocated as transient_reset
  // will be cleared out
  card.assignToTerminal(terminal)
  val jCard = terminal.connect("*")
  return jCard.basicChannel
}


/**
 * As opposed to [getEmulatorCardChannel], get a [CardChannel] from a physical card.
 *
 * No particular preference is given when electing terminals and cards, so this will
 * give the first card under the first connected terminal.
 */
fun getPhysicalCardChannel(): CardChannel {
  val reader = TerminalFactory.getDefault().terminals().list(CardTerminals.State.CARD_PRESENT)
    .firstOrNull() ?: throw Exception("no terminal found with card present")
  assert(reader.isCardPresent)

  val card = reader.connect("*")
  return card.basicChannel
}


/**
 * Dump the content of a [ResponseAPDU] to console.
 */
fun ResponseAPDU.dump() {
  val data = this.data

  val sb = StringBuilder()
  sb.append("\t<< ${sw.toUShort().toHexString(HexFormat.UpperCase)}")

  // if data is present in this apdu, dump a hex string of it
  if (data.isNotEmpty()) sb.append(", data: ${data.toHexString(HexFormat.UpperCase)}")

  println(sb.toString())
}


/**
 * Get the human-readable name of an error code defined in [Errno].
 */
fun getErrorName(error: Int): String {
  Errno::class.java.declaredFields.forEach { field ->
    try {
      if (field.getInt(Errno::class.java) == error)
        return field.name
    } catch (e: Exception) {
      return@forEach
    }
  }

  return "unknown"
}


/**
 * Get the human-readable name of an instruction listed in [CardInstructions].
 */
fun getInstructionName(ins: Int): String {
  CardInstructions::class.java.declaredFields.forEach { field ->
    try {
      if (field.getInt(Errno::class.java) == ins)
        return field.name
    } catch (e: Exception) {
      return@forEach
    }
  }

  return ins.toUByte().toHexString(HexFormat.UpperCase)
}


/**
 * Print the CLA byte in hex if it is not [CardInstructions.APP_CLASS]
 * (i.e. an instruction not issued to our applet).
 */
fun getClassName(cla: Int): String =
  if (cla.toByte() == CardInstructions.APP_CLASS) "" else "cla: ${cla.toByte().toHexString(HexFormat.UpperCase)}, "


/**
 * Convert a short to its hex representation.
 */
fun Short.asByteArray(): ByteArray {
  val buffer = ByteBuffer.allocate(2)
  buffer.putShort(this)
  return buffer.array()
}


/**
 * Get a human-readable representation of a path in an ORAM tree
 * (physically stored in a short).
 */
fun Short.asPath(): String {
  val sb = StringBuilder()
  (0..15).forEach { sb.append(this.rotateRight(it).and(1)) }
  return sb.toString().reversed()
}

