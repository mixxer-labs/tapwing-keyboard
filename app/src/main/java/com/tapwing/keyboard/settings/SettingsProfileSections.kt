// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.settings

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ui.theme.TapwingMotion
import com.tapwing.keyboard.data.PersonalProfile
import com.tapwing.keyboard.data.SmartFieldType
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.ime.AutofillEnvironmentState
import com.tapwing.keyboard.ime.AutofillProviderInspector
import com.tapwing.keyboard.ime.InlineAutofillCoordinator
import com.tapwing.keyboard.ime.InlineAutofillStatus
import com.tapwing.keyboard.ui.keyboard.title
import androidx.compose.foundation.lazy.LazyListScope

import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState

internal fun LazyListScope.personalProfileDetailsSections(
    profile: PersonalProfile,
    liveAge: Int?,
    learnedValues: Map<SmartFieldType, List<String>>,
    dictionaryStore: AdaptiveDictionaryStore,
    firstNameState: MutableState<String>,
    lastNameState: MutableState<String>,
    birthDateState: MutableState<String>,
    streetState: MutableState<String>,
    postalCodeState: MutableState<String>,
    cityState: MutableState<String>,
    countryState: MutableState<String>,
    companyState: MutableState<String>,
    websiteState: MutableState<String>,
    newEmailState: MutableState<String>,
    newPhoneState: MutableState<String>,
    addressExpandedState: MutableState<Boolean>,
    learnedRevisionState: MutableIntState,
    saveProfile: ((PersonalProfile) -> PersonalProfile) -> Unit
) {
    var firstName by firstNameState
    var lastName by lastNameState
    var birthDate by birthDateState
    var street by streetState
    var postalCode by postalCodeState
    var city by cityState
    var country by countryState
    var company by companyState
    var website by websiteState
    var newEmail by newEmailState
    var newPhone by newPhoneState
    var addressExpanded by addressExpandedState
    var learnedRevision by learnedRevisionState
    // 3. Core Personal Profile (Name, Birthday + live Age, Emails, Phones)
    item {
        Column {
            AppleSectionHeader(stringResource(R.string.profile_personal_header))
            AppleGroupedSurface {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.profile_first_name),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            AppleInlineField(
                                value = firstName,
                                onValueChange = { firstName = it },
                                placeholder = stringResource(R.string.profile_first_name_hint)
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.profile_last_name),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            AppleInlineField(
                                value = lastName,
                                onValueChange = { lastName = it },
                                placeholder = stringResource(R.string.profile_last_name_hint)
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.profile_birthdate),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (liveAge != null) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = stringResource(R.string.profile_age_auto_fmt, liveAge),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        AppleInlineField(
                            value = birthDate,
                            onValueChange = { birthDate = it },
                            placeholder = stringResource(R.string.profile_birthdate_hint)
                        )
                    }

                    AppleHairlineDivider(startIndent = 0.dp)

                    // Multiple Email Addresses
                    Text(
                        text = stringResource(R.string.profile_emails),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    profile.emails.forEachIndexed { idx, email ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = email,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = {
                                    saveProfile { p -> p.copy(emails = p.emails.filterIndexed { i, _ -> i != idx }) }
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_delete),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            AppleInlineField(
                                value = newEmail,
                                onValueChange = { newEmail = it },
                                placeholder = stringResource(R.string.profile_email_hint)
                            )
                        }
                        FilledTonalButton(
                            enabled = newEmail.trim().contains("@"),
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            onClick = {
                                val clean = newEmail.trim()
                                if (clean.contains("@")) {
                                    saveProfile { p -> p.copy(emails = (p.emails + clean).distinctBy { it.lowercase() }) }
                                    newEmail = ""
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }

                    AppleHairlineDivider(startIndent = 0.dp)

                    // Multiple Phone Numbers
                    Text(
                        text = stringResource(R.string.profile_phones),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    profile.phones.forEachIndexed { idx, phone ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = phone,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = {
                                    saveProfile { p -> p.copy(phones = p.phones.filterIndexed { i, _ -> i != idx }) }
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_delete),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            AppleInlineField(
                                value = newPhone,
                                onValueChange = { newPhone = it },
                                placeholder = stringResource(R.string.profile_phone_hint)
                            )
                        }
                        FilledTonalButton(
                            enabled = newPhone.count(Char::isDigit) >= 6,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            onClick = {
                                val clean = newPhone.trim()
                                if (clean.count(Char::isDigit) >= 6) {
                                    saveProfile { p -> p.copy(phones = (p.phones + clean).distinct()) }
                                    newPhone = ""
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    // 4. Collapsible Address, Company & Website section (keeps screen sleek & uncluttered)
    item {
        AppleGroupedSurface {
            SettingsDisclosure(
                title = stringResource(R.string.profile_address_disclosure),
                expanded = addressExpanded
            ) {
                addressExpanded = !addressExpanded
            }
            AnimatedVisibility(
                visible = addressExpanded,
                enter = fadeIn(TapwingMotion.fastEffects()) + expandVertically(TapwingMotion.defaultSpatial()),
                exit = fadeOut(TapwingMotion.fastEffects()) + shrinkVertically(TapwingMotion.fastSpatial())
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AppleHairlineDivider(startIndent = 0.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.profile_street), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AppleInlineField(
                            value = street,
                            onValueChange = { street = it },
                            placeholder = stringResource(R.string.profile_street_hint)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(modifier = Modifier.weight(0.42f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.profile_postal), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            AppleInlineField(
                                value = postalCode,
                                onValueChange = { postalCode = it },
                                placeholder = "10115"
                            )
                        }
                        Column(modifier = Modifier.weight(0.58f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.profile_city), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            AppleInlineField(
                                value = city,
                                onValueChange = { city = it },
                                placeholder = "Berlin"
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.profile_country), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            AppleInlineField(
                                value = country,
                                onValueChange = { country = it },
                                placeholder = stringResource(R.string.profile_country_hint)
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.profile_company), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            AppleInlineField(
                                value = company,
                                onValueChange = { company = it },
                                placeholder = stringResource(R.string.profile_optional)
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.profile_website), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AppleInlineField(
                            value = website,
                            onValueChange = { website = it },
                            placeholder = "https://..."
                        )
                    }
                }
            }
        }
    }

    // 5. Dynamically auto-detected values (1-tap promote into profile or delete)
    if (learnedValues.isNotEmpty()) {
        item {
            Column {
                AppleSectionHeader(stringResource(R.string.profile_autodetected_header))
                AppleGroupedSurface {
                    val entries = learnedValues.entries.flatMap { (type, vals) -> vals.map { type to it } }.take(12)
                    entries.forEachIndexed { index, (fieldType, value) ->
                        if (index > 0) AppleHairlineDivider(startIndent = 16.dp)
                        val typeLabel = when (fieldType) {
                            SmartFieldType.FIRST_NAME -> stringResource(R.string.profile_first_name)
                            SmartFieldType.LAST_NAME -> stringResource(R.string.profile_last_name)
                            SmartFieldType.FULL_NAME -> stringResource(R.string.profile_type_name)
                            SmartFieldType.EMAIL -> "E-Mail"
                            SmartFieldType.PHONE -> stringResource(R.string.profile_type_phone)
                            SmartFieldType.STREET_ADDRESS -> stringResource(R.string.profile_type_address)
                            SmartFieldType.POSTAL_CODE -> stringResource(R.string.profile_type_zip)
                            SmartFieldType.CITY -> stringResource(R.string.profile_city)
                            SmartFieldType.BIRTHDATE -> stringResource(R.string.profile_birthdate)
                            SmartFieldType.COMPANY -> stringResource(R.string.profile_company)
                            else -> fieldType.name
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(value, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(typeLabel, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(
                                onClick = {
                                    saveProfile { p ->
                                        when (fieldType) {
                                            SmartFieldType.EMAIL -> p.copy(emails = (p.emails + value).distinctBy { it.lowercase() })
                                            SmartFieldType.PHONE -> p.copy(phones = (p.phones + value).distinct())
                                            SmartFieldType.FIRST_NAME -> p.copy(firstName = value)
                                            SmartFieldType.LAST_NAME -> p.copy(lastName = value)
                                            SmartFieldType.FULL_NAME -> {
                                                val parts = value.split(' ').filter { it.isNotBlank() }
                                                if (parts.size >= 2) p.copy(firstName = parts.first(), lastName = parts.drop(1).joinToString(" "))
                                                else p.copy(firstName = value)
                                            }
                                            SmartFieldType.STREET_ADDRESS -> p.copy(street = value)
                                            SmartFieldType.POSTAL_CODE -> p.copy(postalCode = value)
                                            SmartFieldType.CITY -> p.copy(city = value)
                                            SmartFieldType.BIRTHDATE -> p.copy(birthDate = value)
                                            SmartFieldType.COMPANY -> p.copy(company = value)
                                            else -> p
                                        }
                                    }
                                    dictionaryStore.removeLearnedProfileValue(fieldType, value)
                                    learnedRevision++
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(stringResource(R.string.btn_save), fontSize = 12.sp)
                            }
                            IconButton(
                                onClick = {
                                    dictionaryStore.removeLearnedProfileValue(fieldType, value)
                                    learnedRevision++
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_delete),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalActionRow(
                        title = stringResource(R.string.profile_clear_learned),
                        textColor = MaterialTheme.colorScheme.error
                    ) {
                        dictionaryStore.clearAllLearnedProfileValues()
                        learnedRevision++
                    }
                }
                AppleSectionFooter(stringResource(R.string.profile_learned_footer))
            }
        }
    }
}

@Composable
internal fun AutofillDiagnosticRow(
    ok: Boolean,
    label: String,
    detail: String
) {
    val tint = if (ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(
                text = detail,
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
