package kg.smartcard.recursive.oram

import kg.smartcard.recursive.host.asPath
import java.nio.ByteBuffer


const val BLOCK_BYTE_SIZE = 8  // 2 byte for path, 4 byte for balance, 2 byte for counter
const val BLOCK_PER_BUCKET = 4  // 8 blocks per bucket
const val BUCKET_BYTE_SIZE = BLOCK_BYTE_SIZE * BLOCK_PER_BUCKET


/**
 * Represents a bucket in an ORAM tree, contains [BLOCK_PER_BUCKET] blocks
 * per bucket and each block is [BLOCK_BYTE_SIZE] long, mounting to
 * [BUCKET_BYTE_SIZE] byte of storage per bucket.
 */
class ORAMBucket private constructor(val raw: ByteArray) {
  companion object {
    fun new() = ORAMBucket(ByteArray(BUCKET_BYTE_SIZE))
  }

  /**
   * Update the content of the bucket.
   * Used when card returns updated buckets to the host.
   */
  fun set(newData: ByteArray) = newData.copyInto(raw, 0)
}


/**
 * Represents a tree ORAM. It contains a single root bucket, and spans
 * out thereafter like a binary tree. Each step is taken based on the
 * corresponding bit in a given path.
 */
class TreeORAM private constructor(val raw: Array<Array<ORAMBucket>>) {
  companion object {
    /**
     * Creates a simple ORAM tree. All buckets are uninitialised
     * (thus zeroed out).
     */
    fun new(depth: Int): TreeORAM = TreeORAM(
      Array<Array<ORAMBucket>>(depth + 1) { level ->
        Array<ORAMBucket>(1 shl level) {
          ORAMBucket.new()
        }
      }
    )

    /**
     * Creates an index ORAM tree.
     *
     * In short, an index ORAM tree is a tree of the same depth D
     * as the main tree. Its lower half contains the navigator blocks
     * L from 0 to 2^(D-1) each of which contains path pointing to
     * 2L and 2L+1. Its top half contains paths of all blocks in the
     * main tree.
     *
     * When looking up, one starts with navigator block 0 whose location
     * is always fixed, then traverses down the path until they reach
     * a leaf navigator block in the top half, where the path to the actual
     * block in the main tree is stored.
     */
    fun newForIndex(mainTreeDepth: Int): TreeORAM {
      // index tree need to be the same depth as the main tree
      // since the data blocks need N/2 (since we have c=2),
      // and the "recursive blocks" need another N/2
      val tree = new(mainTreeDepth)

      // then we need to initialise the bottom level
      // navigator blocks (i.e. the ones that contain paths
      // of lower level navigator blocks)
      tree.bottomLevelBuckets.forEachIndexed { id, bucket ->
        // otherwise each bucket should contain a block
        // whose id is the bucket number B and contains the path
        // to the block 2B and 2B+1, which are 2B and 2B+1 still
        // block := (short) content id; (short) own path;
        //          (short) 2B; (short) 2B+1
        val wrapper = ByteBuffer.wrap(bucket.raw)
        wrapper.putShort(id.toShort())
        wrapper.putShort(id.toShort())

        // for the top half of blocks that contains the path in the main tree
        // we only initialise their id and path but not the content (i.e. content = 0)
        if (id >= (1 shl (mainTreeDepth - 1)))
          return@forEachIndexed

        wrapper.putShort((id * 2).toUShort().toShort())
        wrapper.putShort((id * 2 + 1).toUShort().toShort())
      }

      return tree
    }
  }

  fun getBucket(level: Int, index: Int) = raw[level][index]

  /**
   * Get the root bucket.
   */
  val rootBucket get() = getBucket(0, 0)

  /**
   * Get the leaf buckets.
   */
  val bottomLevelBuckets get() = raw.last()

  /**
   * Dump the content of the tree.
   *
   * Each block is assumed to contain two paths when rendering their
   * human-readable representation.
   */
  fun dump() {
    println("== oram server dump ==")
    raw.forEachIndexed { i, level ->
      println("level $i")
      level.forEachIndexed bucketLoop@{ j, bucket ->
        val sb = StringBuilder()
        val wrapper = ByteBuffer.wrap(bucket.raw)
        var found = false
        while (wrapper.hasRemaining()) {
          val id = wrapper.getShort().toUShort().toInt()
          val path = wrapper.getShort()
          val balance = wrapper.getInt()
          val leftPath = balance.shr(16).toShort()
          val rightPath = balance.and(0x0000FFFF).toShort()
          if (id != 0) {
            sb.append(
              "\t\t -> household $id, path ${path.asPath()} = ${path.toUShort()}, balance $balance " +
                  "(${leftPath.asPath()} = ${leftPath.toUShort()}, ${rightPath.asPath()} = ${rightPath.toUShort()})\n"
            )
            found = true
          }
        }

        if (!found) return@bucketLoop

        println("\t -> bucket $j")
        print(sb.toString())
      }
    }
  }
}
