package kg.smartcard.recursive.host.command

import test.oram.recursive.CardInstructions
import javax.smartcardio.CardChannel

fun CardChannel.dumpKey(which: Byte) =
    transmitAndVerify(makeCommand(CardInstructions.INS_DUMP_KEY, p1 = which))

fun CardChannel.loadKey(which: Byte, data: ByteArray) =
    transmitAndVerify(makeCommand(CardInstructions.INS_LOAD_KEY, p1 = which, data = data))