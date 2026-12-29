package com.example.ui.screens.sakinah

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.SakinahBlockedWebsiteEntity
import com.example.platform.DomainBlockingEngine
import com.example.platform.DomainValidationResult
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.theme.LocalMawaqeetTokens

/**
 * Independent «قفل المواقع الإلكترونية» management section inside Sakinah.
 * Kept strictly separate from App Blocking in the interface while both can operate
 * independently or together inside the same locking session.
 */
internal fun LazyListScope.websiteBlockingSection(
    blockedWebsites: List<SakinahBlockedWebsiteEntity>,
    accessibilityEnabled: Boolean,
    overlayEnabled: Boolean,
    onAddClick: () -> Unit,
    onEditClick: (SakinahBlockedWebsiteEntity) -> Unit,
    onToggleEnabled: (SakinahBlockedWebsiteEntity, Boolean) -> Unit,
    onDeleteClick: (SakinahBlockedWebsiteEntity) -> Unit
) {
    item(key = "web_block_header") {
        SakinahSectionHeader("قفل المواقع الإلكترونية", Icons.Rounded.PublicOff) {
            FilledTonalButton(
                onClick = onAddClick,
                modifier = Modifier.heightIn(min = 48.dp).testTag("sakinah_add_website_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("إضافة موقع")
            }
        }
    }

    item(key = "web_block_rule_summary") {
        val tokens = LocalMawaqeetTokens.current
        val enabledCount = blockedWebsites.count { it.isEnabled }
        SakinahCard(
            tintColor = if (!accessibilityEnabled) tokens.goldContainer else null,
            borderColor = tokens.gold.copy(alpha = 0.45f),
            contentPadding = 12.dp
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "قواعد النطاقات المحظورة ($enabledCount مفعّل من أصل ${blockedWebsites.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (!accessibilityEnabled) tokens.onGoldContainer else tokens.primaryText
                )
                Text(
                    "يُطبع كل عنوان تلقائياً (حذف http/https و www والمنفذ والمسار). يمكنك تحديد كل نطاق ليشمل النطاقات الفرعية (مثل m.example.com) أو النطاق المحدد فقط.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (!accessibilityEnabled) tokens.onGoldContainer else tokens.secondaryText
                )
                if (!accessibilityEnabled) {
                    Text(
                        "تنبيه: يتطلب حظر المواقع في المتصفحات تفعيل «خدمة إمكانية الوصول» من الإعدادات." +
                            if (!overlayEnabled) " ويُوصى أيضاً بمنح إذن «الظهور فوق التطبيقات» لتغطية تقسيم الشاشة والنوافذ العائمة." else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.warningColor
                    )
                }
            }
        }
    }

    if (blockedWebsites.isEmpty()) {
        item(key = "web_block_empty") {
            MawaqeetEmptyState(
                Icons.Rounded.Language,
                "لا توجد مواقع إلكترونية محظورة",
                "أضف نطاقاً مثل example.com لاستخدامه بمفرده أو مع حظر التطبيقات ضمن نفس جلسة سكينة."
            )
        }
    } else {
        items(blockedWebsites, key = { "web_${it.id}" }) { site ->
            val tokens = LocalMawaqeetTokens.current
            SakinahCard(
                onClick = { onEditClick(site) },
                contentPadding = 12.dp,
                modifier = Modifier.testTag("sakinah_website_card_${site.id}")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        if (site.isEnabled) Icons.Rounded.PublicOff else Icons.Rounded.Public,
                        contentDescription = null,
                        tint = if (site.isEnabled) tokens.goldText else tokens.secondaryText,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (site.label.isNotBlank()) site.label else site.normalizedDomain,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = site.normalizedDomain,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = tokens.goldText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (site.includeSubdomains) {
                                "يشمل النطاقات الفرعية (*.${site.normalizedDomain})"
                            } else {
                                "النطاق المحدد فقط"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    IconButton(
                        onClick = { onEditClick(site) },
                        modifier = Modifier.testTag("sakinah_website_edit_${site.id}")
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = "تعديل الموقع", tint = tokens.goldText)
                    }
                    Switch(
                        checked = site.isEnabled,
                        onCheckedChange = { onToggleEnabled(site, it) },
                        modifier = Modifier.testTag("sakinah_website_toggle_${site.id}")
                    )
                    IconButton(
                        onClick = { onDeleteClick(site) },
                        modifier = Modifier.testTag("sakinah_website_delete_${site.id}")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الموقع")
                    }
                }
            }
        }
    }

    item(key = "web_block_compatibility_disclosure") {
        val tokens = LocalMawaqeetTokens.current
        val browserNames = remember {
            DomainBlockingEngine.KNOWN_BROWSERS.take(10).joinToString("، ") { it.displayNameAr }
        }
        SakinahCard(contentPadding = 12.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = tokens.infoColor, modifier = Modifier.size(18.dp))
                    Text("التوافق والقيود الواقعية لقفل المواقع", style = MaterialTheme.typography.titleSmall)
                }
                Text(
                    "• المتصفحات المدعومة عبر فحص شريط العنوان: $browserNames وغيرها.\n" +
                        "• الخصوصية: لا يقرأ التطبيق كلمات المرور أو محتوى الصفحات أو سجل التصفح، ويحفظ قائمة النطاقات محلياً فقط.\n" +
                        "• القيود التقنية: المتصفحات التي تُخفي شريط العنوان، أو العروض المدمجة (WebView) داخل تطبيقات أخرى، أو التحديثات المفاجئة لمعرّفات واجهة المتصفح قد لا تُرصد لحظياً؛ ولا يدّعي التطبيق حجباً كاملاً على مستوى الشبكة أو VPN.",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
            }
        }
    }
}

@Composable
internal fun BlockedWebsiteEditorDialog(
    existing: SakinahBlockedWebsiteEntity?,
    existingDomains: List<SakinahBlockedWebsiteEntity>,
    onDismiss: () -> Unit,
    onSave: (SakinahBlockedWebsiteEntity) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var rawInput by remember(existing) { mutableStateOf(existing?.normalizedDomain.orEmpty()) }
    var label by remember(existing) { mutableStateOf(existing?.label.orEmpty()) }
    var includeSubdomains by remember(existing) { mutableStateOf(existing?.includeSubdomains ?: true) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val liveValidation = remember(rawInput) {
        if (rawInput.isBlank()) null else DomainBlockingEngine.validateAndNormalize(rawInput)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (existing == null) "إضافة موقع محظور" else "تعديل موقع محظور")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = rawInput,
                    onValueChange = {
                        rawInput = it
                        validationError = null
                    },
                    label = { Text("عنوان الموقع أو النطاق") },
                    placeholder = { Text("مثال: facebook.com أو https://www.example.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("website_domain_input")
                )

                when (liveValidation) {
                    is DomainValidationResult.Valid -> {
                        Surface(
                            color = tokens.selectedContainer,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "النطاق بعد التطبيع: ${liveValidation.normalizedDomain}",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.onSelectedContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                    is DomainValidationResult.Invalid -> {
                        Text(
                            text = liveValidation.errorMessageAr,
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.errorColor
                        )
                    }
                    null -> Unit
                }

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("اسم توضيحي (اختياري)") },
                    placeholder = { Text("مثال: مواقع التواصل") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("website_label_input")
                )

                Text("قاعدة مطابقة النطاقات الفرعية", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { includeSubdomains = true },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = includeSubdomains, onClick = { includeSubdomains = true })
                    Column(modifier = Modifier.weight(1f)) {
                        Text("يشمل النطاقات الفرعية (مستحسن)", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "يحظر example.com وكل فروعه مثل m.example.com.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { includeSubdomains = false },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = !includeSubdomains, onClick = { includeSubdomains = false })
                    Column(modifier = Modifier.weight(1f)) {
                        Text("النطاق المحدد فقط", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "يحظر النطاق الأساسي فقط (مع توحيد www.) ولا يشمل النطاقات الفرعية الأخرى.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                }

                if (validationError != null) {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.errorColor
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val result = DomainBlockingEngine.validateAndNormalize(rawInput)
                    if (result is DomainValidationResult.Invalid) {
                        validationError = result.errorMessageAr
                        return@Button
                    }
                    val valid = result as DomainValidationResult.Valid
                    val duplicate = existingDomains.any {
                        it.normalizedDomain == valid.normalizedDomain && it.id != (existing?.id ?: -1L)
                    }
                    if (duplicate) {
                        validationError = "هذا النطاق (${valid.normalizedDomain}) مضاف بالفعل."
                        return@Button
                    }
                    val now = System.currentTimeMillis()
                    val base = existing ?: SakinahBlockedWebsiteEntity(
                        rawInput = rawInput.trim(),
                        normalizedDomain = valid.normalizedDomain,
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                    onSave(
                        base.copy(
                            rawInput = rawInput.trim(),
                            normalizedDomain = valid.normalizedDomain,
                            includeSubdomains = includeSubdomains,
                            label = label.trim(),
                            updatedAtMillis = now
                        )
                    )
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("website_save_button")
            ) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("إلغاء") }
        }
    )
}
