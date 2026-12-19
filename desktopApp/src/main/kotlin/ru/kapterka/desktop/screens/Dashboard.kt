package ru.kapterka.desktop.screens

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.kapterka.desktop.AppState
import ru.kapterka.desktop.Section
import ru.kapterka.desktop.data.Fmt
import ru.kapterka.desktop.load
import ru.kapterka.desktop.theme.KColors
import ru.kapterka.desktop.theme.KType
import ru.kapterka.desktop.ui.*
import java.time.LocalTime

@Composable
fun DashboardScreen(state: AppState, onScan: () -> Unit) {
    val d = load(state.refresh) { state.api.dashboard() }
    val name = state.session?.user?.name?.split(' ')?.getOrNull(1) ?: ""
    val hello = when (LocalTime.now().hour) { in 5..11 -> "Доброе утро"; in 12..17 -> "Добрый день"; else -> "Добрый вечер" }
    TopBar(state, "$hello, $name", "Сводка по организации на сегодня", onScan)
    Body {
        d.error?.let { ErrorBanner(it) }
        val data = d.data ?: run { if (d.loading) Loading(); return@Body }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            KpiTile("Всего единиц", data.total.toString(), "на ${Fmt.moneyShort(data.totalCost)}", Modifier.weight(1f))
            KpiTile("Выдано", data.issued.toString(), "на ${data.issuedPeople} ${Fmt.plural(data.issuedPeople, "сотруднике", "сотрудниках", "сотрудниках")}", Modifier.weight(1f))
            KpiTile("В ремонте", data.repair.toString(), if (data.repair == 0) "всё исправно" else "взять нельзя", Modifier.weight(1f))
            KpiTile("Просрочено", data.overdue.toString(), if (data.overdue == 0) "все вернули вовремя" else "на ${Fmt.money(data.overdueCost)}", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            KCard(Modifier.weight(1f)) {
                T("Требует внимания", KType.h2)
                if (data.attention.isEmpty()) {
                    T("Всё в порядке: просрочек, возвратов на проверку и близкого ТО нет.", KType.body, KColors.textSecondary)
                }
                data.attention.forEachIndexed { i, a ->
                    if (i > 0) Divider()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        val (icon, bg) = when (a.kind) {
                            "acceptance" -> KIcons.inbox to KColors.statusCheckSoft
                            "overdue" -> KIcons.clock to KColors.statusDangerSoft
                            "writeoff" -> KIcons.close to KColors.statusDangerSoft
                            "ppe" -> KIcons.user to KColors.statusIssuedSoft
                            "stock" -> KIcons.layers to KColors.statusRepairSoft
                            else -> KIcons.wrench to KColors.statusRepairSoft
                        }
                        IconCircle(icon, bg)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            T(a.title, KType.subtitle)
                            T(a.subtitle, KType.small, KColors.textSecondary)
                        }
                        when (a.kind) {
                            "acceptance" -> KButton("Открыть приёмку", { state.open(Section.ACCEPTANCE) }, style = BtnStyle.Secondary)
                            "ppe" -> KButton("Открыть сотрудников", { state.open(Section.EMPLOYEES) }, style = BtnStyle.Secondary)
                            "stock" -> KButton("Оформить приход", { state.open(Section.CONSUMABLES) }, style = BtnStyle.Secondary)
                            "writeoff" -> KButton(if (state.isAdmin) "Решить" else "Открыть", { a.assetId?.let(state::openAsset) }, style = BtnStyle.Secondary)
                            else -> KButton("Открыть", { a.assetId?.let(state::openAsset) }, style = BtnStyle.Secondary)
                        }
                    }
                }
            }
            KCard(Modifier.width(380.dp)) {
                T("Последние действия", KType.h2)
                if (data.events.isEmpty()) T("Пока ничего не происходило.", KType.body, KColors.textSecondary)
                data.events.forEach { e ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Avatar(e.actorName.split(' ').take(2).joinToString("") { it.take(1) })
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            T("${e.assetName} · ${e.inv}", KType.smallStrong, maxLines = 1)
                            T(e.text, KType.small, maxLines = 2)
                            T(Fmt.when_(e.at), KType.caption, KColors.textSecondary)
                        }
                    }
                }
            }
        }
    }
}
