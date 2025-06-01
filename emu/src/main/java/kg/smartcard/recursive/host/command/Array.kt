@file:OptIn(ExperimentalUnsignedTypes::class)

package kg.smartcard.recursive.host.command

import test.oram.recursive.ManagedArray
import test.oram.recursive.CardInstructions
import java.nio.ByteBuffer
import javax.smartcardio.CardChannel
import kotlin.math.min


const val MAX_CARD_ARRAY_ID = 4
const val MAX_CARD_ARRAY_LENGTH = ManagedArray.MAX_SUPPORTED_LEN.toInt()

/**
 * Ask the card to initialise the managed arrays.
 * @see ManagedArray.initialise
 */
fun CardChannel.initialiseTransientArrays() =
  transmitAndVerify(makeCommand(ins = CardInstructions.INS_INIT_TRANSIENT_ARR))

/**
 * Load data into a managed array.
 * @param index target array index
 * @param array source array
 */
fun CardChannel.loadCardArray(index: Int, array: ByteArray) {
  assert(array.size <= MAX_CARD_ARRAY_LENGTH)
  assert(index in 1..MAX_CARD_ARRAY_ID)

  // split the array into pieces of size 240 bytes
  val buffer = ByteArray(252)
  var pos = 0
  var first = true

  while (pos < array.size) {
    // write [currentStart, currentStart + 240) to card
    val end = min(pos + 250, array.size)
    assert(pos <= Short.MAX_VALUE)

    buffer[1] = (pos % 0x100).toUByte().toByte()
    buffer[0] = (pos / 0x100).toUByte().toByte()
    array.copyInto(buffer, 2, pos, end)

    val cmd = makeCommand(
      CardInstructions.INS_LOAD_ARR,
      p1 = index, p2 = if (first) 1 else 0,
      data = buffer.sliceArray(0..<(end - pos + 2))
    )

    transmitAndVerify(cmd)

    first = false
    pos = end
  }
}


/**
 * Copy the content of a managed array out of the card.
 * @param index source array index
 * @param offset offset in the source array
 * @param len length of data to copy out
 * @return the data copied from the card
 */
fun CardChannel.dumpCardArray(index: Int, offset: Int, len: Int): ByteArray {
  assert(index in 1..MAX_CARD_ARRAY_ID)
  assert(offset in 0..<MAX_CARD_ARRAY_LENGTH)
  assert(len in 0..MAX_CARD_ARRAY_LENGTH)
  assert((offset + len) in 0..MAX_CARD_ARRAY_LENGTH)

  val outBuf = ByteArray(len)
  val inBuf = ByteArray(2)
  val inBufWriter = ByteBuffer.wrap(inBuf)

  var retrieved = 0
  while (retrieved < len) {
    val thisLen = min(250, len - retrieved)
    inBufWriter.putShort(retrieved.toShort())

    val cmd = makeCommand(CardInstructions.INS_DUMP_ARR, p1 = index, p2 = thisLen, data = inBuf);
    val resp = transmitAndVerify(cmd)

    resp.data.copyInto(outBuf, retrieved)
    retrieved += resp.data.size

    inBufWriter.clear()
  }

  return outBuf
}