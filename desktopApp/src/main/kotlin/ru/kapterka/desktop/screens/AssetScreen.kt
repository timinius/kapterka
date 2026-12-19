package ru.kapterka.desktop.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.kapterka.desktop.AppState
import ru.kapterka.desktop.data.Fmt
import ru.kapterka.desktop.data.Labels
import ru.kapterka.desktop.data.upload
import ru.kapterka.desktop.load
import ru.kapterka.desktop.theme.KColors
import ru.kapterka.desktop.theme.KType
import ru.kapterka.desktop.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toComposeImageBitmap
import ru.kapterka.desktop.theme.KShapes
import ru.kapterka.shared.WriteOffDecision
import ru.kapterka.shared.AssetStatus
import ru.kapterka.shared.EventType

@Composable
fun AssetScreen(state: AppState, id: Long, onScan: () -> Unit) {
    val asset = load(id, state.refresh) { state.api.asset(id) }
    val history = load(id, state.refresh) { state.api.history(id) }
    val locs = load(state.refresh) { state.api.locations() }
    var tab by remember { mutableStateOf(0) }
    var moving by remember { mutableStateOf(false) }
    var repairing by remember { mutableStateOf(false) }
    var writingOff by remember { mutableStateOf(false) }
    val pendingWo = load(id, state.refresh) { state.api.writeOffs(true).firstOrNull { it.asset.id == id } }
    val files = load(id, state.refresh) { state.api.attachments(id) }
    val launch = rememberLauncher(state)
    val a = asset.data

    TopBar(state, "Карточка единицы", a?.let { "Каталог  ›  ${it.categoryName}  ›  ${it.inv}" }, onScan)
    Body {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.clickable { state.assetId = null }.hand()) {
            Ico(KIcons.back, 18.dp, KColors.iconStrong); T("К каталогу", KType.smallStrong)
        }
        asset.error?.let { ErrorBanner(it) }
        if (a == null) { if (asset.loading) Loading(); return@Body }

        pendingWo.data?.let { wo ->
            Row(
                Modifier.fillMaxWidth().clip(KShapes.lg).background(KColors.statusDangerSoft).padding(20.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Ico(KIcons.alert, 28.dp, KColors.iconDanger)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    T("Заявка на списание: ${wo.reason.title}", KType.subtitle)
                    T((if (wo.comment.isNotBlank()) "«${wo.comment}» · " else "") + "оформил ${Fmt.short(wo.requestedBy)} ${Fmt.when_(wo.requestedAt)}", KType.small)
                    if (!state.isAdmin) T("Ждёт решения администратора. До тех пор единицу нельзя взять.", KType.small, KColors.textSecondary)
                }
                if (state.isAdmin) {
                    KButton("Отклонить", { launch { val r = state.api.decideWriteOff(WriteOffDecision(wo.id, false)); state.notify(r.message); state.changed() } }, style = BtnStyle.Secondary)
                    KButton("Списать", { launch { val r = state.api.decideWriteOff(WriteOffDecision(wo.id, true)); state.notify(r.message); state.changed() } }, style = BtnStyle.Danger, icon = KIcons.check)
                }
            }
        }

        KCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.clickable {
                    val f = ru.kapterka.desktop.data.SaveDialog.chooseOpen("Фото единицы", listOf("jpg", "jpeg", "png"))
                    if (f != null) launch { state.api.upload(a.id, "photo", f); state.notify("Фото добавлено"); state.changed() }
                }.hand()) {
                    val photo = a.photoId
                    if (photo != null) Photo(state, photo, 96.dp) else Thumb(96.dp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    T(a.name, KType.h1)
                    T(listOf(a.inv, a.categoryName, a.model).filter { it.isNotBlank() }.joinToString(" · "), KType.small, KColors.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusChip(a.status)
                        if (a.overdue) OverdueChip()
                        if (a.serviceSoon && a.status != AssetStatus.REPAIR) ServiceChip()
                        if (a.writeOffPending) Chip("На списании", KColors.statusDanger, KColors.statusDangerSoft)
                    }
                }
                val active = a.status != AssetStatus.WRITTEN_OFF
                if (active) KButton("Переместить", { moving = true }, style = BtnStyle.Secondary, icon = KIcons.move, enabled = a.status != AssetStatus.ISSUED)
                if (a.status == AssetStatus.AVAILABLE && !a.writeOffPending) KButton("В ремонт", { repairing = true }, style = BtnStyle.Secondary, icon = KIcons.wrench)
                KButton("Печать метки", { Labels.save(listOf(a.label()), "Метка_${a.inv}") }, style = BtnStyle.Secondary, icon = KIcons.printer)
                if (active && !a.writeOffPending) KButton("Списать", { writingOff = true }, style = BtnStyle.Danger)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            listOf("Сведения", "История · ${history.data?.size ?: 0}", "Документы · ${files.data?.count { it.kind == "doc" } ?: 0}").forEachIndexed { i, t ->
                Column(Modifier.clickable { tab = i }.hand(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    T(t, if (tab == i) KType.subtitle else KType.smallStrong, if (tab == i) KColors.textPrimary else KColors.textSecondary)
                    Box(Modifier.height(2.dp).width(if (tab == i) 80.dp else 0.dp).background(KColors.borderFocus))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (tab == 2) {
                KCard(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T("Документы", KType.h2, modifier = Modifier.weight(1f))
                        KButton("Добавить файл", {
                            val f = ru.kapterka.desktop.data.SaveDialog.chooseOpen("Документ: чек, паспорт, гарантийный талон", emptyList())
                            if (f != null) launch { state.api.upload(a.id, "doc", f); state.notify("Документ добавлен"); state.changed() }
                        }, style = BtnStyle.Secondary, icon = KIcons.plus)
                    }
                    T("Чеки, паспорта, гарантийные талоны — до 10 МБ. Нажмите на фото слева вверху, чтобы добавить или заменить его.", KType.small, KColors.textSecondary)
                    val docs = files.data.orEmpty().filter { it.kind == "doc" }
                    if (docs.isEmpty()) T("Документов пока нет.", KType.small, KColors.textSecondary)
                    docs.forEach { d ->
                        HoverRow({
                            launch {
                                val bytes = state.api.download(d.id)
                                val tmp = java.io.File(System.getProperty("java.io.tmpdir"), "kapterka-" + d.id + "-" + d.name).apply { writeBytes(bytes) }
                                ru.kapterka.desktop.data.SaveDialog.open(tmp)
                            }
                        }) {
                            Ico(KIcons.inventory, 20.dp)
                            Column(Modifier.weight(1f)) {
                                T(d.name, KType.smallStrong, maxLines = 1)
                                T("${d.size / 1024} КБ · ${Fmt.when_(d.at)} · ${Fmt.short(d.by)}", KType.caption, KColors.textSecondary)
                            }
                            T("Открыть", KType.smallStrong, KColors.textLink)
                        }
                    }
                }
            } else if (tab == 0) {
                KCard(Modifier.weight(1f)) {
                    T("Сведения", KType.h2)
                    Pairs(listOf(
                        "Категория" to a.categoryName, "Модель" to a.model.ifBlank { "—" },
                        "Серийный номер" to a.serial.ifBlank { "—" }, "Стоимость" to Fmt.money(a.cost),
                        "Дата покупки" to Fmt.date(a.purchaseDate), "Гарантия до" to Fmt.date(a.warrantyUntil),
                        "Место" to a.locationName, "Следующее ТО" to Fmt.date(a.nextServiceDate),
                    ))
                    if (a.extra.isNotEmpty()) {
                        Divider()
                        T("Дополнительные поля категории", KType.subtitle)
                        Pairs(a.extra.toList())
                    }
                }
            } else {
                KCard(Modifier.weight(1f)) {
                    T("История", KType.h2)
                    history.data.orEmpty().forEach { e ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val (icon, bg) = when (e.type) {
                                EventType.ISSUED -> KIcons.take to KColors.statusIssuedSoft
                                EventType.RETURNED -> KIcons.giveBack to KColors.statusCheckSoft
                                EventType.ACCEPTED -> KIcons.check to KColors.statusAvailableSoft
                                EventType.TO_REPAIR -> KIcons.wrench to KColors.statusRepairSoft
                                EventType.MOVED -> KIcons.move to KColors.bgSubtle
                                EventType.REPAIRED -> KIcons.check to KColors.statusAvailableSoft
                                EventType.WRITE_OFF_REQUESTED -> KIcons.alert to KColors.statusDangerSoft
                                EventType.WRITTEN_OFF -> KIcons.close to KColors.statusDangerSoft
                                EventType.WRITE_OFF_REJECTED -> KIcons.check to KColors.bgSubtle
                                else -> KIcons.plus to KColors.bgSubtle
                            }
                            IconCircle(icon, bg, 36.dp)
                            Column(Modifier.weight(1f)) {
                                T(e.text, KType.small)
                                T("${Fmt.when_(e.at)} · ${Fmt.short(e.actorName)}", KType.caption, KColors.textSecondary)
                            }
                        }
                    }
                }
            }
            Column(Modifier.width(360.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                KCard(Modifier.fillMaxWidth()) {
                    T("Сейчас", KType.h2)
                    if (a.holderName != null && (a.status == AssetStatus.ISSUED || a.status == AssetStatus.CHECK)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Avatar(a.holderName!!.split(' ').take(2).joinToString("") { it.take(1) })
                            T(a.holderName!!, KType.smallStrong)
                        }
                        a.issuedAt?.let { Line(KIcons.calendar, "Взял ${Fmt.when_(it)}") }
                        a.dueAt?.let { Line(KIcons.clock, (if (a.overdue) "Должен был вернуть " else "Вернуть до ") + Fmt.when_(it), a.overdue) }
                        if (a.status == AssetStatus.CHECK) Line(KIcons.inbox, "Вернул — ждёт проверки в «Приёмке»")
                    } else when (a.status) {
                        AssetStatus.REPAIR -> Line(KIcons.wrench, "В ремонте" + (a.repairReason?.let { ": «$it»" } ?: ""))
                        AssetStatus.WRITTEN_OFF -> Line(KIcons.close, "Списана")
                        else -> Line(KIcons.check, if (a.writeOffPending) "На складе, ждёт решения о списании" else "На месте, можно взять")
                    }
                    Line(KIcons.place, a.locationName)
                }
                KCard(Modifier.fillMaxWidth(), gap = 12.dp) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        QrCode(a.code, 112.dp)
                        T(a.inv, KType.subtitle)
                        T("Код для сканера: ${a.code}", KType.caption, KColors.textSecondary)
                    }
                }
            }
        }
    }
    if (moving && a != null) MoveDialog(state, locs.data.orEmpty(), listOf(a.id), { moving = false }) { moving = false; state.changed() }
    if (repairing && a != null) StartRepairDialog(state, a, planned = false, { repairing = false }) { repairing = false; state.changed() }
    if (writingOff && a != null) WriteOffDialog(state, a, { writingOff = false }) { writingOff = false; state.changed() }
}

/** Фото единицы с сервера (загружается один раз и кешируется на время экрана). */
@Composable
fun Photo(state: AppState, id: Long, size: androidx.compose.ui.unit.Dp) {
    val img = load(id) {
        val bytes = state.api.download(id)
        org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
    }
    val bmp = img.data
    if (bmp == null) Thumb(size)
    else androidx.compose.foundation.Image(bmp, null, Modifier.size(size).clip(ru.kapterka.desktop.theme.KShapes.md), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
}

@Composable
private fun Pairs(items: List<Pair<String, String>>) = items.chunked(2).forEach { row ->
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        row.forEach { (k, v) ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T(k, KType.small, KColors.textSecondary); T(v, KType.smallStrong)
            }
        }
        if (row.size == 1) Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun Line(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, danger: Boolean = false) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Ico(icon, 18.dp, if (danger) KColors.iconDanger else KColors.iconDefault)
        T(text, KType.small, if (danger) KColors.textDanger else KColors.textPrimary)
    }
