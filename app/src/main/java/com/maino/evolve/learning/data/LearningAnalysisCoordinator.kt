package com.maino.evolve.learning.data

import androidx.room.withTransaction
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.LearningProposalEntity
import com.maino.evolve.learning.domain.SequenceBuilder
import com.maino.evolve.learning.domain.miner.FrequencySequenceMiner
import com.maino.evolve.learning.domain.miner.TemporalRoutineDetector
import com.maino.evolve.learning.domain.model.ProposalStatus
import com.maino.evolve.learning.domain.proposal.ProposalGenerator
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

data class LearningRunSummary(
    val sourceEvents: Int,
    val usableEvents: Int,
    val sessions: Int,
    val patterns: Int,
    val newProposals: Int
)

/**
 * Connects the existing device-event store to offline pattern mining and durable proposals.
 * It does not execute actions or silently enable permissions.
 */
class LearningAnalysisCoordinator(
    private val database: EvolveDatabase,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    private val eventDao get() = database.eventDao()
    private val proposalDao get() = database.learningProposalDao()
    private val workflowRepository by lazy { com.maino.evolve.data.WorkflowRepository(database.workflowDao()) }
    fun observePendingProposals(): Flow<List<LearningProposalEntity>> = proposalDao.observePending()

    suspend fun analyseSince(since: Instant = Instant.now().minusSeconds(DEFAULT_LOOKBACK_SECONDS)): LearningRunSummary {
        val storedEvents = eventDao.since(since.toEpochMilli())
        val events = storedEvents.mapNotNull(DeviceEventMapper::map)
        if (events.size < MINIMUM_EVENTS) {
            return LearningRunSummary(storedEvents.size, events.size, 0, 0, 0)
        }

        val sessions = SequenceBuilder().buildSessions(events)
        if (sessions.isEmpty()) {
            return LearningRunSummary(storedEvents.size, events.size, 0, 0, 0)
        }

        val frequencyPatterns = FrequencySequenceMiner(
            minSupport = MINIMUM_SUPPORT,
            zoneId = zoneId
        ).mine(sessions)
        val temporalPatterns = TemporalRoutineDetector(
            minSupport = TEMPORAL_MINIMUM_SUPPORT,
            zoneId = zoneId
        ).mine(sessions)
        val patterns = (frequencyPatterns + temporalPatterns).distinctBy { it.id }
        val generator = ProposalGenerator()
        var inserted = 0
        patterns.asSequence()
            .filter { it.confidence >= MINIMUM_CONFIDENCE && it.support >= MINIMUM_SUPPORT }
            .forEach { pattern ->
                val proposalId = UUID.nameUUIDFromBytes(
                    ("maino-evolve-proposal:" + pattern.id).toByteArray(Charsets.UTF_8)
                ).toString()
                val proposal = generator.generate(pattern).copy(id = proposalId)
                val entity = LearningProposalEntity(
                    id = proposal.id,
                    patternId = proposal.patternId,
                    title = proposal.title,
                    explanation = proposal.explanation,
                    proposalJson = ProposalJsonCodec.encode(proposal),
                    confidence = proposal.confidence,
                    riskLevel = proposal.riskLevel.name,
                    support = pattern.support,
                    createdAt = proposal.createdAt.toEpochMilli()
                )
                if (proposalDao.insertIfNew(entity) != -1L) inserted++
            }

        return LearningRunSummary(
            sourceEvents = storedEvents.size,
            usableEvents = events.size,
            sessions = sessions.size,
            patterns = patterns.size,
            newProposals = inserted
        )
    }

    /** Approval records consent only; deployment remains a separate guarded operation. */
    suspend fun decideProposal(id: String, approved: Boolean): Boolean = database.withTransaction {
        val status = if (approved) ProposalStatus.APPROVED.name else ProposalStatus.REJECTED.name
        val changed = proposalDao.decidePending(id, status) == 1
        if (!changed) return@withTransaction false
        if (approved) {
            val entity = proposalDao.getById(id)
                ?: throw IllegalStateException("Approved proposal disappeared before draft creation.")
            // Status change and deterministic draft upsert commit or roll back together.
            workflowRepository.createDraftFromApprovedProposal(entity)
        }
        true
    }

    /** Repairs an existing approved proposal's draft idempotently. */
    suspend fun ensureApprovedProposalDraft(id: String): Boolean = database.withTransaction {
        val entity = proposalDao.getById(id) ?: return@withTransaction false
        if (entity.status != ProposalStatus.APPROVED.name) return@withTransaction false
        workflowRepository.createDraftFromApprovedProposal(entity)
        true
    }

    suspend fun wipeLearningData() {
        proposalDao.deleteAll()
        eventDao.deleteAll()
    }

    suspend fun enforceRetention(days: Int = DEFAULT_RETENTION_DAYS) {
        val safeDays = days.coerceIn(1, 365)
        val cutoff = Instant.now().minusSeconds(safeDays * 86_400L).toEpochMilli()
        eventDao.deleteOlderThan(cutoff)
        proposalDao.deleteResolvedBefore(cutoff)
    }

    companion object {
        const val MINIMUM_EVENTS = 10
        const val MINIMUM_SUPPORT = 3
        const val MINIMUM_CONFIDENCE = 0.45f
        const val TEMPORAL_MINIMUM_SUPPORT = 4
        const val DEFAULT_RETENTION_DAYS = 21
        const val DEFAULT_LOOKBACK_SECONDS = 14L * 86_400L
    }
}
