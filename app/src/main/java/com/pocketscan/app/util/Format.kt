package com.pocketscan.app.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val dateFormat = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
private val dateTimeFormat = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault())

fun formatDate(millis: Long): String = dateFormat.format(Date(millis))

fun formatDateTime(millis: Long): String = dateTimeFormat.format(Date(millis))
