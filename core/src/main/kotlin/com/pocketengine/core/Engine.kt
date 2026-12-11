package com.pocketengine.core

import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.SettingsStore
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.f01.ActiveSessionSourceGuard
import com.pocketengine.core.f01.BalanceQuery
import com.pocketengine.core.f01.MoneyGuard
import com.pocketengine.core.f01.MoneySourceRepository
import com.pocketengine.core.f01.SourceService
import com.pocketengine.core.f02.FundRepository
import com.pocketengine.core.f02.FundService
import com.pocketengine.core.f03.EntryService
import com.pocketengine.core.f03.ReportEngine
import com.pocketengine.core.f04.TagRepository
import com.pocketengine.core.f04.TagService
import com.pocketengine.core.f04.TagStats
import com.pocketengine.core.f05.DebtPayment
import com.pocketengine.core.f05.DebtQuery
import com.pocketengine.core.f05.DebtService
import com.pocketengine.core.f05.DebtSettlement
import com.pocketengine.core.f06.HubService
import com.pocketengine.core.f06.SessionClose
import com.pocketengine.core.f06.SessionOrders
import com.pocketengine.core.f06.SessionReport
import com.pocketengine.core.f06.SessionService
import com.pocketengine.core.f07.ReconcileHistory
import com.pocketengine.core.f07.ReconcileService
import com.pocketengine.core.f08.SearchEngine
import com.pocketengine.core.f09.BackupExporter
import com.pocketengine.core.f09.BackupRestorer
import com.pocketengine.core.f09.LegacyV2Importer
import com.pocketengine.core.f10.AutoLock
import com.pocketengine.core.f10.PinService

/**
 * Composition root for the whole business core. `:app` talks only to this.
 */
class Engine(val db: SqlDatabase) {

    val settings = SettingsStore(db)
    val audit = AuditLog(db)

    val sourceRepository = MoneySourceRepository(db)
    val fundRepository = FundRepository(db)
    val balance = BalanceQuery(db, fundRepository)
    val guard = MoneyGuard(db, balance, settings)

    val sources = SourceService(
        db = db,
        balance = balance,
        funds = fundRepository,
        audit = audit,
        sessionGuard = ActiveSessionSourceGuard { sourceId ->
            db.queryLong(
                """
                SELECT COUNT(*) AS c FROM session_sources ss
                JOIN work_sessions ws ON ws.id = ss.session_id
                WHERE ws.status = 'active' AND ss.source_id = ?
                """.trimIndent(),
                listOf(sourceId)
            ) > 0
        }
    )

    val funds = FundService(db, balance, fundRepository, audit)

    val tags = TagRepository(db)
    val tagService = TagService(db, audit)
    val tagStats = TagStats(db)
    val reports = ReportEngine(db)
    val entries = EntryService(db, balance, settings, audit, tags)

    val debts = DebtService(db, guard, entries, audit)
    val debtPayments = DebtPayment(db, debts.repository, entries, audit)
    val debtSettlement = DebtSettlement(db, debts.repository, entries, balance, audit)
    val debtQuery = DebtQuery(db)

    val sessions = SessionService(db, balance, audit)
    val sessionOrders = SessionOrders(db, sessions, entries, audit)
    val sessionClose = SessionClose(db, balance, sessions, sessionOrders, audit)
    val hub = HubService(db, sessions, entries, audit)
    val sessionReport = SessionReport(db)

    val reconcile = ReconcileService(db, balance, audit)
    val reconcileHistory = ReconcileHistory(db)

    val search = SearchEngine(db, reports)

    val backupExporter = BackupExporter(db, settings)
    val backupRestorer = BackupRestorer(db)
    val legacyImporter = LegacyV2Importer(db)

    val pin = PinService(db, settings)
    val autoLock = AutoLock(settings)
}
