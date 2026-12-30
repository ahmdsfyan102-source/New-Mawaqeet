package com.example.ui.screens.sakinah

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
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
import com.example.data.local.SakinahAppListEntity
import com.example.data.local.SakinahBlockedWebsiteEntity
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.theme.LocalMawaqeetTokens

/**
 * Combined «قفل التطبيقات والمواقع» section uniting:
 * 1. Application blocking rules with real installed app icons, names, search,
 *    multi-select add/remove, and individual enable/disable toggles.
 * 2. Website blocking rules (existing [websiteBlockingSection] preserved intact).
 */
internal fun LazyListScope.combinedBlockingSection(
    subTab: Int, // 0 = Apps, 1 = Websites
    onSubTabChange: (Int) -> Unit,
    blockedAppEntries: List<SakinahAppListEntity>,
    installedAppsByPkg: Map<String, InstalledAppEntry>,
    blockedWebsites: List<SakinahBlockedWebsiteEntity>,
    accessibilityEnabled: Boolean,
    overlayEnabled: Boolean,
    onOpenAddAppsPicker: () -> Unit,
    onToggleAppRuleEnabled: (SakinahAppListEntity, Boolean) -> Unit,
    onDeleteAppRule: (SakinahAppListEntity) -> Unit,
    onAddWebsiteClick: () -> Unit,
    onEditWebsiteClick: (SakinahBlockedWebsiteEntity) -> Unit,
    onToggleWebsiteEnabled: (SakinahBlockedWebsiteEntity, Boolean) -> Unit,
    onDeleteWebsiteClick: (SakinahBlockedWebsiteEntity) -> Unit
) {
    item(key = "blocking_sub_switcher") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val activeAppsCount = blockedAppEntries.count { !it.isAllowed }
            val activeSitesCount = blockedWebsites.count { it.isEnabled }
            FilterChip(
                selected = subTab == 0,
                onClick = { onSubTabChange(0) },
                leadingIcon = { Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("التطبيقات ($activeAppsCount)") },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sakinah_block_subtab_apps")
            )
            FilterChip(
                selected = subTab == 1,
                onClick = { onSubTabChange(1) },
                leadingIcon = { Icon(Icons.Rounded.PublicOff, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("المواقع ($activeSitesCount)") },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sakinah_block_subtab_websites")
            )
        }
    }

    if (subTab == 0) {
        item(key = "app_block_header") {
            SakinahSectionHeader("التطبيقات المحظورة", Icons.Rounded.Block) {
                FilledTonalButton(
                    onClick = onOpenAddAppsPicker,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("sakinah_add_blocked_apps_btn")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("إدارة التطبيقات")
                }
            }
        }

        item(key = "app_block_info") {
            val tokens = LocalMawaqeetTokens.current
            SakinahCard(
                tintColor = if (!accessibilityEnabled) tokens.goldContainer else null,
                borderColor = tokens.gold.copy(alpha = 0.42f),
                contentPadding = 12.dp
            ) {
                Text(
                    "اختر التطبيقات المثبّتة المراد حظرها ويمكنك إيقاف أو تفعيل كل قاعدة على حدة دون حذفها. تُحفظ القواعد محلياً وتعمل مع جلسات القفل المخصص والمجدول.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (!accessibilityEnabled) tokens.onGoldContainer else tokens.secondaryText
                )
            }
        }

        if (blockedAppEntries.isEmpty()) {
            item(key = "app_block_empty") {
                MawaqeetEmptyState(
                    Icons.Rounded.Apps,
                    "لم تُضف تطبيقات محظورة بعد",
                    "اضغط «إدارة التطبيقات» لاختيار التطبيقات التي ترغب في تقييدها."
                )
            }
        } else {
            items(blockedAppEntries, key = { "blk_app_${it.packageName}" }) { entry ->
                val tokens = LocalMawaqeetTokens.current
                val installed = installedAppsByPkg[entry.packageName]
                val displayName = installed?.label ?: entry.appLabel.ifBlank { entry.packageName }
                val ruleEnabled = !entry.isAllowed // isAllowed=false => actively blocked rule

                SakinahCard(contentPadding = 12.dp) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppIconBadge(icon = installed?.icon, label = displayName, size = 40.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                displayName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (ruleEnabled) "مفعّل للحظر • ${entry.packageName}" else "متوقف مؤقتاً • ${entry.packageName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (ruleEnabled) tokens.goldText else tokens.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = ruleEnabled,
                            onCheckedChange = { enabled -> onToggleAppRuleEnabled(entry, enabled) }
                        )
                        IconButton(onClick = { onDeleteAppRule(entry) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "إزالة التطبيق")
                        }
                    }
                }
            }
        }
    } else {
        websiteBlockingSection(
            blockedWebsites = blockedWebsites,
            accessibilityEnabled = accessibilityEnabled,
            overlayEnabled = overlayEnabled,
            onAddClick = onAddWebsiteClick,
            onEditClick = onEditWebsiteClick,
            onToggleEnabled = onToggleWebsiteEnabled,
            onDeleteClick = onDeleteWebsiteClick
        )
    }
}
