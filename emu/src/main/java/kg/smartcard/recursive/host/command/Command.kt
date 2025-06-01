@file:OptIn(ExperimentalStdlibApi::class)

package kg.smartcard.recursive.host.command

import test.oram.recursive.CardInstructions
import kg.smartcard.recursive.host.dump
import kg.smartcard.recursive.host.getClassName
import kg.smartcard.recursive.host.getErrorName
import kg.smartcard.recursive.host.getInstructionName
import javax.smartcardio.CardChannel
import javax.smartcardio.CommandAPDU
import javax.smartcardio.ResponseAPDU


/**
 * Assemble an APDU command. This includes:
 *
 * CLA := 1 byte (using default value of [CardInstructions.APP_CLASS])
 *
 * INS := 1 byte
 *
 * P1 := 1 byte
 *
 * P2 := 1 byte
 *
 * DATA := optional, variable length
 *
 * @return the assembled command that could be issued to the card using [transmitAndVerify]
 */
fun makeCommand(
  ins: Number, p1: Number = 0x00, p2: Number = 0x00, cls: Number = CardInstructions.APP_CLASS,
  data: ByteArray? = null
): CommandAPDU =
  if (data == null)
    CommandAPDU(cls.toInt(), ins.toInt(), p1.toInt(), p2.toInt())
  else CommandAPDU(cls.toInt(), ins.toInt(), p1.toInt(), p2.toInt(), data)


/**
 * Shorthand for assembling a command and issuing it to the card.
 */
fun CardChannel.command(
  ins: Number, p1: Number = 0x00, p2: Number = 0x00, cls: Number = CardInstructions.APP_CLASS,
  data: ByteArray? = null
) = transmit(makeCommand(ins, p1, p2, cls, data))


/**
 * Controls whether to dump the APDU communication with the card.
 */
private const val DUMP_COMMAND = false


/**
 * Transmit a [CommandAPDU] to the card and parse the response.
 * This also verifies the response status code, and in case of failure
 * (i.e. not 9000), try to inquire the card for last error.
 *
 * @param command command to transmit to the card
 * @return response from the card
 */
fun CardChannel.transmitAndVerify(command: CommandAPDU): ResponseAPDU {
  if (DUMP_COMMAND) println(
    ">> ${getClassName(command.cla)}" +
        "ins: ${getInstructionName(command.ins)}, " +
        "p1: ${command.p1.toUByte().toHexString(HexFormat.UpperCase)}, " +
        "p2: ${command.p2.toUByte().toHexString(HexFormat.UpperCase)}, " +
        "data: ${command.data.toHexString(HexFormat.UpperCase)}"
  )

  // invoke transfer hooks so we can collect info about how much traffic
  // was exchanged between the host and the card
  TransferHook.recordSendBytes(command.bytes)
  val resp = transmit(command)
  TransferHook.recordReceiveBytes(resp.bytes)

  if (DUMP_COMMAND) resp.dump()

  if (resp.sw != 0x9000) {
    // there's something wrong, try to get the last error
    val err = command(ins = CardInstructions.INS_GET_LAST_ERROR)
    if (err.sw != 0x9000)
      println("\t\t -> unable to get last error: ${err.sw.toHexString(HexFormat.UpperCase)}")
    else {
      val data = err.data.toHexString(HexFormat.UpperCase)
      println("\t\t -> last error: $data (${getErrorName(data.toInt(16))})")
    }

    throw APDUExecutionException("failed executing APDU")
  }
  return resp
}


class APDUExecutionException(msg: String) : Exception(msg)