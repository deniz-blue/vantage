package blue.deniz.vantage.core

import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
fun newCalendarMarkId() = Uuid.random().toString()

@OptIn(ExperimentalUuidApi::class)
fun newOpenEvntId() = "urn:uuid:${Uuid.random()}"
