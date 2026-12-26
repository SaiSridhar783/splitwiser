package com.splitwiseclone.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.splitwiseclone.R
import com.splitwiseclone.bridge.MoneyFormatter
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Builds and launches payment deep-links (UPI, Venmo) or falls back to sharing payment details.
 */
class PaymentIntentHelper(private val context: Context) {

    /** Builds a standard `upi://pay` URI string for Indian UPI apps. */
    fun buildUpiUri(
        payeeAddress: String,
        payeeName: String,
        amountMinor: Long,
        currency: String = "INR",
        minorUnitDigits: Int = MoneyFormatter.minorUnitDigits(currency),
        note: String = "Splitwiser settlement",
    ): Uri {
        val decimalAmount = BigDecimal.valueOf(amountMinor, minorUnitDigits)
            .setScale(minorUnitDigits.coerceAtLeast(0), RoundingMode.HALF_UP)
            .toPlainString()
        return Uri.Builder()
            .scheme("upi")
            .authority("pay")
            .appendQueryParameter("pa", payeeAddress.trim())
            .appendQueryParameter("pn", payeeName.trim())
            .appendQueryParameter("am", decimalAmount)
            .appendQueryParameter("cu", currency.uppercase())
            .appendQueryParameter("tn", note.trim())
            .build()
    }

    /** Opens an arbitrary payment URI (such as one returned by `rust-core` UPI builder). */
    fun openPaymentUri(uriString: String): Result<Unit> = runCatching {
        val uri = Uri.parse(uriString)
        val intent = Intent(Intent.ACTION_VIEW, uri)
        val chooser = Intent.createChooser(intent, context.getString(R.string.payment_choose_app)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(chooser)
        } catch (e: ActivityNotFoundException) {
            throw IllegalStateException("No app installed that can handle this payment link.", e)
        }
    }

    /** Opens a UPI payment intent directly from payee details and minor-unit amount. */
    fun launchUpiPayment(
        payeeAddress: String,
        payeeName: String,
        amountMinor: Long,
        currency: String = "INR",
        minorUnitDigits: Int = MoneyFormatter.minorUnitDigits(currency),
        note: String = "Splitwiser settlement",
    ): Result<Unit> {
        if (payeeAddress.isBlank()) {
            return Result.failure(IllegalArgumentException("Payee UPI ID is required"))
        }
        if (amountMinor <= 0L) {
            return Result.failure(IllegalArgumentException("Amount must be greater than zero"))
        }
        val uri = buildUpiUri(payeeAddress, payeeName, amountMinor, currency, minorUnitDigits, note)
        return openPaymentUri(uri.toString())
    }

    /** Checks whether at least one installed app handles `upi://pay` links. */
    fun isUpiAppAvailable(): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
        return intent.resolveActivity(context.packageManager) != null
    }

    /** Launches a Venmo payment deep-link when installed. */
    fun launchVenmoPayment(
        amountMinor: Long,
        currency: String = "USD",
        minorUnitDigits: Int = MoneyFormatter.minorUnitDigits(currency),
        note: String = "Splitwiser settlement",
    ): Result<Unit> {
        val decimalAmount = BigDecimal.valueOf(amountMinor, minorUnitDigits)
            .setScale(minorUnitDigits.coerceAtLeast(0), RoundingMode.HALF_UP)
            .toPlainString()
        val uri = Uri.Builder()
            .scheme("venmo")
            .authority("paycharge")
            .appendQueryParameter("txn", "pay")
            .appendQueryParameter("amount", decimalAmount)
            .appendQueryParameter("note", note.trim())
            .build()
        return openPaymentUri(uri.toString())
    }
}
