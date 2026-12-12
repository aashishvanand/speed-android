package me.aashishvanand.speed.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.aashishvanand.speed.R
import me.aashishvanand.speed.engine.ConnectionType
import me.aashishvanand.speed.engine.QualityGrade
import me.aashishvanand.speed.engine.TestFailure

@Composable
fun TestFailure.title(): String = stringResource(
    when (this) {
        TestFailure.Offline -> R.string.failure_offline_title
        TestFailure.DataNotAllowed -> R.string.failure_data_title
        is TestFailure.Unreachable -> R.string.failure_unreachable_title
        TestFailure.Interrupted -> R.string.failure_interrupted_title
        is TestFailure.Rejected -> R.string.failure_rejected_title
        is TestFailure.Unknown -> R.string.failure_unknown_title
    }
)

@Composable
fun TestFailure.message(): String = when (this) {
    TestFailure.Offline -> stringResource(R.string.failure_offline_message)

    TestFailure.DataNotAllowed -> stringResource(R.string.failure_data_message)

    is TestFailure.Unreachable -> stringResource(if (captivePortal) R.string.failure_captive_message else R.string.failure_unreachable_message)

    TestFailure.Interrupted -> stringResource(R.string.failure_interrupted_message)

    is TestFailure.Rejected -> if (statusCode == 429) {
        stringResource(R.string.failure_rate_limited_message)
    } else {
        stringResource(R.string.failure_rejected_message, statusCode)
    }

    is TestFailure.Unknown -> description
}

@Composable
fun QualityGrade.label(): String = stringResource(
    when (this) {
        QualityGrade.BAD -> R.string.grade_bad
        QualityGrade.POOR -> R.string.grade_poor
        QualityGrade.AVERAGE -> R.string.grade_average
        QualityGrade.GOOD -> R.string.grade_good
        QualityGrade.GREAT -> R.string.grade_great
    }
)

@Composable
fun ConnectionType.label(): String = stringResource(
    when (this) {
        ConnectionType.WIFI -> R.string.connection_wifi
        ConnectionType.CELLULAR -> R.string.connection_cellular
        ConnectionType.ETHERNET -> R.string.connection_ethernet
        ConnectionType.OTHER -> R.string.connection_other
        ConnectionType.UNKNOWN -> R.string.connection_unknown
    }
)

const val PRIVACY_POLICY_URL = "https://speed-ios-website.aashishvanand.workers.dev/privacy"
