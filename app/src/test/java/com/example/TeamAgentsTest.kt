package com.example

import com.example.agent.AutonomyLevel
import com.example.orchestrator.AgentArtifactResult
import com.example.orchestrator.AgentBlackboard
import com.example.orchestrator.AgentRole
import com.example.orchestrator.ProjectManagerAgent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamAgentsTest {

    private fun board() = AgentBlackboard(
        taskId = 1L,
        goal = "Тест",
        autonomyLevel = AutonomyLevel.AUTONOMOUS,
        source = "test"
    )

    private fun ok(role: AgentRole, summary: String) =
        AgentArtifactResult(agent = role, success = true, artifactKey = "${role.key}_r", summary = summary, payload = "готово: $summary")

    @Test
    fun projectManager_reportsDoneFailedAndNextSteps() {
        val bb = board()
        bb.putAgentResult(ok(AgentRole.MEMORY, "контекст собран"))
        bb.putAgentResult(ok(AgentRole.PLANNING, "план из 3 шагов"))
        bb.putAgentResult(
            AgentArtifactResult(
                agent = AgentRole.CODING, success = false, artifactKey = "code_result",
                summary = "Ошибка", payload = "", errorMessage = "нет модели"
            )
        )
        val assigned = listOf(
            AgentRole.MEMORY, AgentRole.PLANNING, AgentRole.CODING, AgentRole.CREATIVE,
            AgentRole.PROJECT_MANAGER, AgentRole.LEARNING
        )

        val status = ProjectManagerAgent.buildStatus(bb, assigned)

        assertEquals(2, status.done)
        assertEquals(2, status.failed) // Developer с ошибкой и Creative без результата
        assertEquals(0, status.waiting)
        assertTrue(status.text.contains("✓ Analyst"))
        assertTrue(status.text.contains("✗ Developer — нет модели"))
        assertTrue(status.text.contains("○ Creative"))
        assertTrue(status.nextSteps.any { it.contains("Developer") })
        // Сам Project Manager и Learning не считаются этапами проекта
        assertTrue(!status.text.contains("Learning Agent"))
    }

    @Test
    fun projectManager_closedProjectHasNoNextSteps() {
        val bb = board()
        bb.putAgentResult(ok(AgentRole.MEMORY, "ок"))
        bb.putAgentResult(ok(AgentRole.RESEARCH, "найдено 3 источника"))

        val status = ProjectManagerAgent.buildStatus(bb, listOf(AgentRole.MEMORY, AgentRole.RESEARCH, AgentRole.LEARNING))

        assertEquals(2, status.done)
        assertTrue(status.nextSteps.isEmpty())
        assertTrue(status.summary.startsWith("Проект закрыт"))
    }

    @Test
    fun rolesMatchTzNamesAndKeepDatabaseKeys() {
        assertEquals("Analyst", AgentRole.PLANNING.titleRu)
        assertEquals("planning", AgentRole.PLANNING.key)
        assertEquals("Developer", AgentRole.CODING.titleRu)
        assertEquals("Researcher", AgentRole.RESEARCH.titleRu)
        assertEquals("Security Auditor", AgentRole.SECURITY.titleRu)
        assertEquals(AgentRole.CREATIVE, AgentRole.fromKey("creative"))
        assertEquals(AgentRole.PROJECT_MANAGER, AgentRole.fromKey("project_manager"))
    }
}
