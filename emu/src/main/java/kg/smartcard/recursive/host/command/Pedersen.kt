package kg.smartcard.recursive.host.command

import kg.smartcard.recursive.Config
import test.oram.recursive.CardInstructions
import java.nio.ByteBuffer
import javax.smartcardio.CardChannel


fun CardChannel.dumpPedersenGenerator(blind: Boolean, compressed: Boolean = false): ByteArray {
  val cmd = makeCommand(
    ins = CardInstructions.INS_GET_PEDERSEN_GENERATOR,
    p1 = if (blind) 1 else 0, p2 = if (compressed) 1 else 0
  )
  val resp = transmitAndVerify(cmd)
  val reader = ByteBuffer.wrap(resp.data)
  val len = reader.getShort().toInt()
  val arr = dumpCardArray(4, 0, len)
  return arr
}


fun CardChannel.loadPedersenParameters(config: Config) {
  val G = config.g.toByteArray()
  val loadG = makeCommand(
    ins = CardInstructions.INS_LOAD_PEDERSEN_PARAMETERS,
    p1 = 1, p2 = G.size.toShort()
  )
  loadCardArray(1, G)
  transmitAndVerify(loadG)

  val H = config.h.toByteArray()
  val loadH = makeCommand(
    ins = CardInstructions.INS_LOAD_PEDERSEN_PARAMETERS,
    p1 = 2, p2 = H.size.toShort()
  )
  loadCardArray(1, H)
  transmitAndVerify(loadH)


  val Q = config.q.toByteArray()
  val loadQ = makeCommand(
    ins = CardInstructions.INS_LOAD_PEDERSEN_PARAMETERS,
    p1 = 3, p2 = Q.size.toShort()
  )
  loadCardArray(1, Q)
  transmitAndVerify(loadQ)
}

