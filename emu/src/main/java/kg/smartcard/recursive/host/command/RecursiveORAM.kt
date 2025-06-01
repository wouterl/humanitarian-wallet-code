package kg.smartcard.recursive.host.command

import kg.smartcard.recursive.host.asByteArray
import kg.smartcard.recursive.oram.BUCKET_BYTE_SIZE
import kg.smartcard.recursive.oram.ORAMBucket
import kg.smartcard.recursive.oram.TreeORAM
import test.oram.recursive.CardInstructions
import java.nio.ByteBuffer
import javax.smartcardio.CardChannel
import kotlin.random.Random


/**
 * Load the household ID for recursive ORAM protocol.
 * Similar to its naive counterpart, the household ID loaded here
 * is not shared with the naive protocol, so they have to be loaded
 * separately.
 *
 * @see loadNaiveORAMHouseholdId
 */
fun CardChannel.loadHouseholdId(householdId: Int) {
  assert(householdId < Short.MAX_VALUE)
  val buf = ByteArray(2)
  val byteBuffer = ByteBuffer.wrap(buf)
  byteBuffer.putShort(householdId.toShort())
  transmitAndVerify(makeCommand(ins = CardInstructions.INS_ORAM_LOAD_HOUSEHOLD_ID, data = buf))
}


/**
 * Set the depth of the ORAM tree. This is the counterpart to
 * [setNaiveORAMCapacity] for the naive protocol, except that the capacity
 * here is specified by the depth of the tree. Naturally, the actual
 * capacity can be computed easily as 2^D.
 *
 * In theory, since the depth is implemented in the applet using a short,
 * the maximum capacity can go up to 2^65535.
 */
fun CardChannel.setTreeORAMDepth(depth: Int) {
  assert(depth > 0 && depth < 32)

  transmitAndVerify(makeCommand(ins = CardInstructions.INS_ORAM_SET_TREE_DEPTH, p1 = depth))
}


const val ORAM_BUCKET_CARD_ARRAY_INDEX = 2


/**
 * Represents the card's response to a [CardInstructions.INS_ORAM_INSPECT_BUCKET]
 * instruction. It contains a few fields:
 *
 * [updated] - whether the bucket has been updated
 *
 * [outCardArrayId] - where the updated bucket can be found
 *
 * [nextLevel] and [nextLevelBucketId] - which bucket the card wants to inspect next
 *
 * [forIndexORAM] - whether the next bucket should be from index or the main tree
 */
data class InspectBucketResult(
  val updated: Boolean,
  val outCardArrayId: Int,
  val nextLevel: Int,
  val nextLevelBucketId: Int,
  val forIndexORAM: Boolean,
  val envelopeLen: Int
) {
  companion object {
    fun from(respData: ByteArray): InspectBucketResult {
      val wrapper = ByteBuffer.wrap(respData)
      val updated = wrapper.get() != 0.toByte()
      val updatedBufferArrId = wrapper.get().toInt()
      val nextLevel = wrapper.getShort().toInt()
      val nextLevelBucketId = wrapper.getShort().toUShort().toInt()
      val forIndexORAM = wrapper.get().toInt()
      val envelopeLen = wrapper.getShort().toInt()
      return InspectBucketResult(
        updated, updatedBufferArrId, nextLevel, nextLevelBucketId,
        forIndexORAM != 0, envelopeLen
      )
    }
  }

  val hasMore = nextLevel != -1 && nextLevelBucketId != -1  // 0xFFFF in signed short

  fun dump() {
    println(
      "\t\t -> ${if (forIndexORAM) "index" else "main"}, ${if (updated) "updated" else "not updated"}, " +
          "out arr id: $outCardArrayId, next level: $nextLevel, next bucket id: $nextLevelBucketId"
    )
  }
}


/**
 * Issue an [CardInstructions.INS_ORAM_INSPECT_BUCKET] instruction to card.
 */
fun CardChannel.inspectBucket(reset: Boolean, forIndexORAM: Boolean, initData: ByteArray): InspectBucketResult {
  val cmd = makeCommand(
    ins = CardInstructions.INS_ORAM_INSPECT_BUCKET,
    p1 = if (reset) 1 else 0,
    p2 = if (forIndexORAM) 1 else 0,
    data = if (reset) initData else null
  )
  val result = transmitAndVerify(cmd).data.run(InspectBucketResult::from)
//  result.dump()
  return result
}


/**
 * Update the bucket based on the response from the card.
 *
 * @param result the card's response
 * @param bucket the bucket that was sent to the card for this response
 */
fun CardChannel.updateTreeORAMBucket(result: InspectBucketResult, bucket: ORAMBucket) {
  if (result.updated) {
    // we need to update the current bucket with the new value from card
    val newData = dumpCardArray(ORAM_BUCKET_CARD_ARRAY_INDEX, 0, BUCKET_BYTE_SIZE + 16)  // 16 bytes of signature
    bucket.set(newData.slice(0..<BUCKET_BYTE_SIZE).toByteArray())
  }
}


/**
 * Run a transaction over the recursive ORAM protocol.
 *
 * Similar to [runNaiveORAMTransaction], this transaction adds a given amount
 * to the balance of the household specified previously to the card by
 * [loadHouseholdId].
 *
 * The protocol runs by first retrieving the path of the household in the main tree
 * from the index tree, and then locating, updating and evicting the blocks
 * down the path in the main tree.
 *
 * The protocol runs on a basic step called [CardInstructions.INS_ORAM_INSPECT_BUCKET].
 * This instruction sends in a bucket to the card and based on the card's response,
 * sends in the next bucket and save the updated bucket from the last round. The process
 * is repeated until the card specifies that no more bucket needs to be sent in.
 */
fun CardChannel.runTreeORAMTransaction(tree: TreeORAM, indexTree: TreeORAM, price: Int? = null) {
  // an ORAM session is started by issuing an INSPECT_BUCKET to the card
  // with p1 (reset) = true and data[0-1] = price, with root bucket in card array 2

  // internal states, tracking which bucket was sent to the card in the previous
  // round and whether it was from the index tree or the main tree
  var lastSentLevel = 0
  var lastSentLevelBucketId = 0
  var first = true
  var forIndexORAM = false
  var lastArrayIndex = ORAM_BUCKET_CARD_ARRAY_INDEX
  var envLen: Int? = null

  // pack the init data
  val randomValue = Random.nextInt().mod(Short.MAX_VALUE)
  val initData = ByteArray(4)
  val initDataFiller = ByteBuffer.wrap(initData)
  initDataFiller.putShort(price?.toShort() ?: 0.toShort())
  initDataFiller.putShort(randomValue)

  // main loop
  while (true) {
    // send in the bucket that the card wants, this is either the root bucket
    // (for first round) or specified by the card response from the last round
    val sourceArray = (if (forIndexORAM) indexTree else tree).getBucket(lastSentLevel, lastSentLevelBucketId).raw
    loadCardArray(
      lastArrayIndex,
      sourceArray + ByteArray(16)  // signature
    )

    // wait for card response
    val result = inspectBucket(first, forIndexORAM, initData)
    first = false

    // get the bucket that was sent in to the card for this round
    val bucket = (if (forIndexORAM) indexTree else tree)
      .getBucket(lastSentLevel, lastSentLevelBucketId)

    // and update it based the card's response
    updateTreeORAMBucket(result, bucket)

    // terminate if the card's done
    if (!result.hasMore) {
      // record the envelope length
      envLen = result.envelopeLen
      break
    }

    // record the states
    lastSentLevel = result.nextLevel
    lastSentLevelBucketId = result.nextLevelBucketId
    forIndexORAM = result.forIndexORAM
    lastArrayIndex = result.outCardArrayId
  }

  val arr = dumpCardArray(4, 0, envLen!!)
  println("dumped envelope, len=$envLen")
}
