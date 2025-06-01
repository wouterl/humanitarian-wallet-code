package kg.smartcard.recursive.host.command

/**
 * Collect figures about the amount of data exchanged between
 * the host and the card.
 */
object TransferHook {
  var totalBytesSent = 0
    private set

  var totalBytesReceived = 0
    private set

  fun recordSendBytes(howMany: Int) {
    totalBytesSent += howMany
  }

  fun recordSendBytes(byteArray: ByteArray) = recordSendBytes(byteArray.size)

  fun recordReceiveBytes(howMany: Int) {
    totalBytesReceived += howMany
  }

  fun recordReceiveBytes(byteArray: ByteArray) = recordReceiveBytes(byteArray.size)

  fun reset() {
    totalBytesSent = 0
    totalBytesReceived = 0
  }
}