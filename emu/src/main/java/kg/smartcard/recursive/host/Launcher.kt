package kg.smartcard.recursive.host

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.default
import com.github.ajalt.clikt.parameters.options.*
import com.github.ajalt.clikt.parameters.types.choice
import com.github.ajalt.clikt.parameters.types.uint
import kg.smartcard.recursive.Config
import kg.smartcard.recursive.host.command.*
import kg.smartcard.recursive.host.key.genECDSAKeyPairForCard
import kg.smartcard.recursive.host.key.genORAMKey
import kg.smartcard.recursive.oram.NaiveORAM
import kg.smartcard.recursive.oram.TreeORAM
import test.oram.recursive.ProtocolApplet
import test.oram.recursive.KeyStore
import test.oram.recursive.Pedersen
import javax.smartcardio.CardChannel


/**
 * Run a single transaction over naive ORAM.
 */
fun runNaiveORAMTransaction(
  channel: CardChannel,
  ecPublicKey: ByteArray, ecPrivateKey: ByteArray,
  oramKey: ByteArray, oramHMACKey: ByteArray,
  capacity: Int, measureTransferTime: Boolean
) =
  channel.run {
    selectApplet()

    initialiseTransientArrays()
    setProcessingMode(measureTransferTime)

    loadKey(KeyStore.T_PUBLIC, ecPublicKey)
    loadKey(KeyStore.T_PRIVATE, ecPrivateKey)
    loadKey(KeyStore.ORAM_KEY, oramKey)
    loadKey(KeyStore.ORAM_HMAC_KEY, oramHMACKey)

    setNaiveORAMCapacity(capacity)
    loadNaiveORAMHouseholdId(80)

    val pedersenConfig = Config.generate()
    loadPedersenParameters(pedersenConfig)

    val arr = NaiveORAM.new(capacity)

    runNaiveORAMTransaction(10, arr)
  }


/**
 * Run a single transaction over recursive tree ORAM.
 */
fun runTreeORAMTransaction(
  channel: CardChannel, ecPublicKey: ByteArray, ecPrivateKey:
  ByteArray, oramKey: ByteArray, oramHMACKey: ByteArray,
  treeDepth: Int, measureTransferTime: Boolean
) =
  channel.run {
    selectApplet()

    initialiseTransientArrays()
    setProcessingMode(measureTransferTime)

    loadKey(KeyStore.T_PUBLIC, ecPublicKey)
    loadKey(KeyStore.T_PRIVATE, ecPrivateKey)
    loadKey(KeyStore.ORAM_KEY, oramKey)
    loadKey(KeyStore.ORAM_HMAC_KEY, oramHMACKey)

    loadHouseholdId(80)
    setTreeORAMDepth(treeDepth)

    val tree = TreeORAM.new(treeDepth)
    val indexTree = TreeORAM.newForIndex(treeDepth)

    runTreeORAMTransaction(tree, indexTree, 10)
  }


/**
 * CLI entrypoint.
 */
class Launcher : CliktCommand() {
  val algorithm by argument(help = "ORAM algorithm to use").choice("naive", "recursive").default("naive")
  val repeatTimes by argument(help = "repeat times").uint().default(3U)
  val treeDepth by option(help = "tree depth for recursive ORAM").uint()
    .check("depth must be between 12 and 32") { it <= 32U && it >= 12U }
  val capacity by option(help = "capacity for naive ORAM").uint()
    .check("capacity must be a power of 12 between 4096 and 65536") { it <= 65536U && it >= 4096U }
  val usePhysicalCard by option(help = "whether to use physical card").flag()
  val measureTransferTime by option(help = "measure transfer time instead of total runtime").flag()

  override fun run() {
    run(
      usePhysicalCard,
      algorithm == "naive",
      repeatTimes.toInt(),
      treeDepth?.toInt(),
      capacity?.toInt(),
      measureTransferTime
    )
  }
}


/**
 * Dispatch and execute CLI commands.
 */
fun run(
  usePhysicalCard: Boolean,
  runNaive: Boolean,
  runTimes: Int,
  treeDepth: Int?,
  capacity: Int?,
  measureTransferTime: Boolean = false
) {
  val channel =
    if (usePhysicalCard) getPhysicalCardChannel()
    else getEmulatorCardChannel(DEFAULT_AID, ProtocolApplet::class.java)

  val (pk, sk) = genECDSAKeyPairForCard()
  val pkBuf = ByteArray(65)
  val skBuf = ByteArray(32)

  // we only need the w and s component from the pk and sk respectively
  // the rest components are known publicly
  pk.getW(pkBuf, 0)
  sk.getS(skBuf, 0)

  val oramKey = genORAMKey()
  val oramKeyBuf = ByteArray(16)
  oramKey.getKey(oramKeyBuf, 0)

  val oramHMACKey = genORAMKey()
  val oramSigKeyBuf = ByteArray(32)
  oramHMACKey.getKey(oramSigKeyBuf, 0)
  oramHMACKey.getKey(oramSigKeyBuf, 16)

  val start = System.nanoTime()

  val (totalSent, totalReceived) = (0..<runTimes).map {
    TransferHook.reset()

    if (runNaive)
      runNaiveORAMTransaction(
        channel, pkBuf, skBuf, oramKeyBuf, oramSigKeyBuf,
        capacity ?: throw Exception("running naive ORAM but capacity not specified"),
        measureTransferTime
      )
    else
      runTreeORAMTransaction(
        channel, pkBuf, skBuf, oramKeyBuf, oramSigKeyBuf,
        treeDepth ?: throw Exception("running recursive ORAM but tree depth not specified"),
        measureTransferTime
      )

    TransferHook.totalBytesSent to TransferHook.totalBytesReceived
  }.fold((0 to 0)) { acc, cur -> acc.first + cur.first to acc.second + cur.second }
    .let { (a, b) -> a / runTimes to b / runTimes }

  val duration = (System.nanoTime() - start) / runTimes / 1e6
  println("elapsed: $duration ms")

  println("bytes sent for every round: $totalSent")
  println("bytes received for every round: $totalReceived")
  println("total transfer rate: ${(totalSent + totalReceived) / duration} Kbps")
}


/**
 * Binary entry point.
 */
fun main(args: Array<String>) = Launcher().main(args)
