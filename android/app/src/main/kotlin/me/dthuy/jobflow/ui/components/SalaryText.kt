package me.dthuy.jobflow.ui.components

import android.icu.text.CompactDecimalFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import java.text.NumberFormat
import java.util.Locale
import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.model.Salary
import me.dthuy.jobflow.domain.model.SalaryPeriod

/**
 * "20,000,000 – 28,000,000 VND per month"; whatever part the posting leaves out is left out. [compact] writes amounts
 * from 10,000 up as "20M", for a card too narrow for the zeros.
 */
@Composable
fun Salary.text(compact: Boolean = false): String? {
    val low = min?.amount(compact)
    val high = max?.amount(compact)
    val amount = when {
        low != null && high != null -> if (low == high) low else "$low – $high"
        low != null -> stringResource(R.string.salary_from, low)
        high != null -> stringResource(R.string.salary_up_to, high)
        else -> return null
    }
    val per = when (period) {
        SalaryPeriod.HOUR -> R.string.job_detail_per_hour
        SalaryPeriod.DAY -> R.string.job_detail_per_day
        SalaryPeriod.WEEK -> R.string.job_detail_per_week
        SalaryPeriod.MONTH -> R.string.job_detail_per_month
        SalaryPeriod.YEAR -> R.string.job_detail_per_year
        SalaryPeriod.UNKNOWN, null -> null
    }
    return listOfNotNull(amount, currency, per?.let { stringResource(it) }).joinToString(" ")
}

private fun Double.amount(compact: Boolean): String = if (compact && this >= COMPACT_FROM) {
    // The default keeps two digits, which would turn 12,500,000 into "12M".
    CompactDecimalFormat.getInstance(Locale.getDefault(), CompactDecimalFormat.CompactStyle.SHORT)
        .apply { maximumSignificantDigits = COMPACT_DIGITS }
        .format(this)
} else {
    NumberFormat.getIntegerInstance().format(this)
}

private const val COMPACT_FROM = 10_000
private const val COMPACT_DIGITS = 3
