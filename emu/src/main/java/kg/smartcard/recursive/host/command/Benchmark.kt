package kg.smartcard.recursive.host.command

import test.oram.recursive.CardInstructions
import javax.smartcardio.CardChannel

fun CardChannel.runBenchmark() {
  transmitAndVerify(makeCommand(ins = CardInstructions.INS_ORAM_BENCHMARK))
}