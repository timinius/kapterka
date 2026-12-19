package ru.kapterka.desktop.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import ru.kapterka.desktop.AppState
import ru.kapterka.desktop.data.Fmt
import ru.kapterka.desktop.load
import ru.kapterka.desktop.theme.KColors
import ru.kapterka.desktop.theme.KShapes
import ru.kapterka.desktop.theme.KType
import ru.kapterka.desktop.ui.*
import ru.kapterka.shared.AcceptRequest
import ru.kapterka.shared.Condition

@Composable
fun AcceptanceScreen(state: AppState, onScan: () -> Unit) {
    val items = load(state.refresh) { state.api.pending() }
    var onlyIssues by remember { mutableStateOf(false) }
    val launch = rememberLauncher(state)
    val all = items.data.orEmpty()
    val shown = if (onlyIssues) all.filter { it.condition == Condition.ISSUES } else all

    TopBar(state, "Приёмка", if (all.isEmpty()) "Возвратов на проверку нет" else "${all.size} ${Fmt.plural(all.size, "возврат ждёт", "возврата ждут", "возвратов ждут")} проверки", onScan)
    Body {
        Row(Modifier.clip(KShapes.full).background(KColors.bgSubtle).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(false to "Все · ${all.size}", true to "С замечаниями · ${all.count { it.condition == Condition.ISSUES }}").forEach { (v, t) ->
                Box(
                    Modifier.clip(KShapes.full).background(if (onlyIssues == v) KColors.bgSurface else KColors.bgSubtle)
                        .clickable { onlyIssues = v }.hand().padding(horizontal = 16.dp, vertical = 8.dp),
                ) { T(t, KType.smallStrong, if (onlyIssues == v) KColors.textPrimary else KColors.textSecondary) }
            }
        }
        items.error?.let { ErrorBanner(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (items.loading && items.data == null) Loading()
                if (!items.loading && shown.isEmpty()) EmptyState(KIcons.inbox, "Всё принято", "Когда сотрудник вернёт инструмент на терминале, он появится здесь для проверки.")
                shown.forEach { p ->
                    KCard(padding = 16.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Thumb(64.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                T(p.asset.name, KType.subtitle, modifier = Modifier.clickable { state.openAsset(p.asset.id) }.hand())
                                T("${p.asset.inv} · вернул ${Fmt.short(p.returnedBy)} ${Fmt.when_(p.returnedAt)}", KType.small, KColors.textSecondary)
                                val ok = p.condition == Condition.OK
                                Row(
                                    Modifier.clip(KShapes.full).background(if (ok) KColors.statusAvailableSoft else KColors.statusRepairSoft).padding(horizontal = 12.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Ico(if (ok) KIcons.check else KIcons.alert, 16.dp, if (ok) KColors.statusAvailable else KColors.statusRepair)
                                    T(if (ok) "Сотрудник отметил: исправен" else "Сотрудник отметил: есть замечания", KType.smallStrong)
                                }
                                if (p.comment.isNotBlank()) T("«${p.comment}»", KType.small)
                            }
                            val accept = { repair: Boolean ->
                                launch { val r = state.api.accept(AcceptRequest(p.asset.id, repair)); state.notify(r.message); state.changed() }
                            }
                            if (p.condition == Condition.OK) {
                                KButton("В ремонт", { accept(true) }, style = BtnStyle.Secondary, icon = KIcons.wrench)
                                KButton("Принять", { accept(false) }, icon = KIcons.check)
                            } else {
                                KButton("Принять", { accept(false) }, style = BtnStyle.Secondary, icon = KIcons.check)
                                KButton("В ремонт", { accept(true) }, icon = KIcons.wrench)
                            }
                        }
                    }
                }
            }
            KCard(Modifier.width(340.dp)) {
                T("Как принимать", KType.h2)
                listOf(
                    "Сверьте номер на наклейке с номером в списке.",
                    "Проверьте комплектность: кейс, насадки, зарядку.",
                    "Включите и проверьте, что работает.",
                    "Нашли проблему — нажмите «В ремонт»: единица уйдёт в ремонт с замечанием сотрудника.",
                ).forEachIndexed { i, s ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(24.dp).clip(KShapes.full).background(KColors.bgBrand), contentAlignment = Alignment.Center) { T("${i + 1}", KType.caption) }
                        T(s, KType.small, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
