package kg.smartcard.recursive.host.command

import kg.smartcard.recursive.host.asByteArray
import kg.smartcard.recursive.oram.BLOCK_SIZE
import kg.smartcard.recursive.oram.CHUNK_BLOCK_COUNT
import kg.smartcard.recursive.oram.NaiveORAM
import test.oram.recursive.CardInstructions
import java.nio.ByteBuffer
import javax.smartcardio.CardChannel
import kotlin.random.Random

/**
 * Load the household ID into the card for naive ORAM transactions.
 *
 * Note that household ID is not shared between naive and recursive ORAM
 * protocols, so they must be loaded separately.
 *
 * @param id household ID, must be representable within a short (i.e. 16 bit)
 */
fun CardChannel.loadNaiveORAMHouseholdId(id: Int) {
  assert(id < Short.MAX_VALUE)
  val cmd = makeCommand(
    ins = CardInstructions.INS_NAIVE_ORAM_LOAD_HOUSEHOLD_ID,
    data = id.toShort().asByteArray()
  )
  transmitAndVerify(cmd)
}


/**
 * Set the capacity of the naive ORAM protocol (i.e. how many unique
 * household IDs can be accommodated). The absolute maximum is 65535
 * because the applet is implemented using a single short for storing
 * the household ID.
 */
fun CardChannel.setNaiveORAMCapacity(newCapacity: Int) {
  assert(newCapacity.toUInt() < UShort.MAX_VALUE)
  val cmd = makeCommand(
    ins = CardInstructions.INS_NAIVE_ORAM_SET_CAPACITY,
    data = newCapacity.toShort().asByteArray()
  )
  transmitAndVerify(cmd)
}


/**
 * Run a transaction over the naive ORAM protocol. The transaction
 * adds a given amount to the balance of the household previously specified
 * to the card using [setNaiveORAMCapacity].
 *
 * @param price the amount to add to the balance of the household
 * @param tree the host ORAM storage
 */
fun CardChannel.runNaiveORAMTransaction(price: Int, tree: NaiveORAM) {
  assert(price < Short.MAX_VALUE)

  // essentially, we iterate over the entire ORAM array and send each block
  // to the card for it to inspect and update, for efficiency, we send multiple
  // blocks at a time (as a chunk)
  //
  // the card decrypts the chunk individually (since the encryption is block-based)
  // and upon finishing processing the last chunk, computes the verifies the
  // signature to verify the authenticity of the data the host has served
  var currentBlockPos = 0
  var first = true
  var count = 1
  val randomValue = Random.nextInt().mod(Short.MAX_VALUE)
  val initData = ByteArray(4)
  val initDataFiller = ByteBuffer.wrap(initData)
  initDataFiller.putShort(price.toShort())
  initDataFiller.putShort(randomValue)

  // load the signature in first to its dedicated array slot
  loadCardArray(3, ByteArray(16))

  // length of the envelope
  var envLen: Int? = null

  // load the ORAM array chunk by chunk
  while (true) {
    loadCardArray(
      2, tree.raw.sliceArray(
        (currentBlockPos * BLOCK_SIZE)..<
            (currentBlockPos + CHUNK_BLOCK_COUNT) * BLOCK_SIZE
      )
    )

    val cmd = makeCommand(
      ins = CardInstructions.INS_NAIVE_ORAM_PROCESS_CHUNK,
      p1 = if (first) 1 else 0, data = if (first) initData else null
    )

    val resp = transmitAndVerify(cmd)

    // prepare to parse the response data
    val newBuffer = ByteArray(16)
    resp.data.copyInto(newBuffer, 2)
    val wrapper = ByteBuffer.wrap(newBuffer)

    // the response tells the host where the card currently is (i.e. which block)
    // and whether the new signature has been computed and should be saved
    currentBlockPos = wrapper.getInt()
    val containsSignature = wrapper.getShort().toInt()

    // the card uses the special block number 0xFFFF to signify that
    // the transaction has completed
    if (currentBlockPos == 0xFFFF || containsSignature == 0xFFFF) {
      envLen = wrapper.getShort().toInt()
      break
    }

    // the host must dump the updated chunk from the card and save it
    dumpCardArray(2, 0, CHUNK_BLOCK_COUNT * BLOCK_SIZE)

    // as well as the new signature following the card's hint
    if (containsSignature == 1) dumpCardArray(3, 0, 16)
    count++

    first = false
  }

  assert(envLen != null)
  var envelope = dumpCardArray(4, 0, envLen!!)

  println("did $count rounds, totalling ${count * CHUNK_BLOCK_COUNT} blocks")
  println("dumped envelope, len=$envLen bytes")
}
