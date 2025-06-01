package kg.smartcard.recursive.host.command

import com.licel.jcardsim.utils.AIDUtil
import test.oram.recursive.CardInstructions
import javax.smartcardio.CardChannel
import javax.smartcardio.CommandAPDU

const val DEFAULT_AID = "03F1FF560B"


fun CardChannel.selectApplet(aid: String = DEFAULT_AID) =
  transmitAndVerify(CommandAPDU(AIDUtil.select(aid)))

/**
 * Set the processing mode of the card.
 *
 * @param disableProcessing When true, disables all but necessary processing for the
 * transaction to still perform logically correctly. This allows us to measure the
 * "transfer" time or "protocol" time for transactions.
 */
fun CardChannel.setProcessingMode(disableProcessing: Boolean) =
  transmitAndVerify(makeCommand(ins = CardInstructions.INS_DISABLE_PROCESSING, p1 = if (disableProcessing) 1 else 0))
