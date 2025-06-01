package kg.smartcard.recursive.oram

const val BLOCK_SIZE = 4
const val CHUNK_BLOCK_COUNT = 32

/**
 * Represents a naive ORAM. This is essentially just a big bulky array
 * that contains N = [BLOCK_SIZE] * blockCount bytes.
 */
class NaiveORAM private constructor(val raw: ByteArray) {
  companion object {
    fun new(totalBlockCount: Int) = NaiveORAM(raw = ByteArray(BLOCK_SIZE * totalBlockCount + 16))
  }
}