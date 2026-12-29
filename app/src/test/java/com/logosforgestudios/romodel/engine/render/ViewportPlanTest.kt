package com.logosforgestudios.romodel.engine.render

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.mesh.PrimitiveGenerator
import com.logosforgestudios.romodel.engine.scene.SceneNode
import com.logosforgestudios.romodel.engine.scene.StudioScene
import com.logosforgestudios.romodel.engine.scene.Transform
import org.junit.Assert.*
import org.junit.Test

class ViewportPlanTest {
    private val mesh = PrimitiveGenerator.createBox(2f, 2f, 2f)
    private val cube = SceneNode(id = "a", name = "Cube", mesh = mesh)
    private val plan = ViewportPlan()
    private val removed = mutableListOf<String?>()
    private val scene = StudioScene(nodes = listOf(cube))
    private fun update(value: StudioScene, grid: Boolean = false) =
        plan.update(value, grid) { removed.add(it) }

    @Test fun rapidEditsKeepOnlyOneReplacementOutOfOneHundredMeshes() {
        val initial = scene.copy(nodes = List(100) { cube.copy(id = "n$it") })
        update(initial, true)
        val requests = generateSequence { plan.take().takeIf { it.isNotEmpty() } }.toList()
        assertTrue(requests.all { it.size <= 16 })
        assertEquals(101, requests.flatten().size)
        assertNull(requests.last().single().node)
        val first = requests.first().first()
        repeat(200) { i ->
            val edited = initial.nodes.first().copy(mesh = mesh.copy(
                vertices = mesh.vertices.copyOf().also { it[0] = i.toFloat() }
            ))
            update(initial.copy(nodes = listOf(edited) + initial.nodes.drop(1)), true)
        }
        assertFalse(plan.current(first))
        assertTrue(plan.current(requests.first()[1]))
        val latest = plan.take().single()
        assertEquals("n0", latest.id)
        assertEquals(199f, latest.node!!.mesh!!.vertices[0], 0f)
        assertTrue(plan.take().isEmpty())
        assertTrue(removed.isEmpty())
    }

    @Test fun movingAnInvisibleParentAndReparentingUseMatricesOnly() {
        fun at(x: Float) = Transform(position = Vec3(x, 0f, 0f))
        val parent = cube.copy(id = "parent", visible = false, transform = at(2f))
        val child = cube.copy(parentId = parent.id, transform = at(3f))
        update(scene.copy(nodes = listOf(child, parent)))
        val upload = plan.take().single()
        assertEquals(Vec3(5f, 0f, 0f), plan.matrix("a").transformPoint(Vec3.ZERO))
        update(scene.copy(nodes = listOf(child, parent.copy(transform = at(7f)))))
        assertTrue(plan.current(upload))
        assertTrue(plan.transformsChanged)
        assertEquals(Vec3(10f, 0f, 0f), plan.matrix("a").transformPoint(Vec3.ZERO))
        update(scene.copy(nodes = listOf(child.copy(parentId = null), parent)))
        assertEquals(Vec3(3f, 0f, 0f), plan.matrix("a").transformPoint(Vec3.ZERO))
        assertTrue(plan.take().isEmpty())
    }

    @Test fun independentGridAndMaterialAndVisibility() {
        update(scene)
        val old = plan.take().single()
        update(scene, true)
        val grid = plan.take().single()
        assertNull(grid.node)
        val changed = cube.copy(material = cube.material.copy(roughness = 0.2f))
        update(scene.copy(nodes = listOf(changed)), true)
        assertFalse(plan.current(old))
        val replacement = plan.take().single()
        assertTrue(plan.current(grid))
        update(scene.copy(nodes = listOf(changed.copy(visible = false))))
        assertFalse(plan.current(grid))
        assertFalse(plan.current(replacement))
        assertEquals(listOf("a", null), removed)
        update(scene)
        assertFalse(plan.current(old))
        assertEquals("a", plan.take().single().id)
        update(scene.copy(nodes = emptyList()))
        assertEquals("a", removed.last())
    }

    @Test fun failedMixedBatchIsIsolatedWithoutRetryLoop() {
        update(scene.copy(nodes = listOf(cube, cube.copy(id = "b"))))
        plan.retrySeparately(plan.take())
        val first = plan.take()
        assertEquals("a", first.single().id)
        plan.retrySeparately(first)
        assertEquals("b", plan.take().single().id)
        assertEquals(0, plan.pendingCount)
    }

    @Test fun slowSculptingCanPreviewButNeverResurrectOrOvertakeTheLastEdit() {
        fun change(x: Float) = update(scene.copy(nodes = listOf(cube.copy(mesh =
            mesh.copy(vertices = mesh.vertices.copyOf().also { it[0] = x })
        ))))
        change(1f)
        val inFlight = plan.take().single()
        change(2f)
        assertFalse(plan.mayDisplay(inFlight))
        change(3f)
        assertTrue(plan.mayDisplay(inFlight))
        assertFalse(plan.current(inFlight))
        val last = plan.take().single()
        assertEquals(3f, last.node!!.mesh!!.vertices[0], 0f)
        assertFalse(plan.mayDisplay(inFlight))
        assertTrue(plan.mayDisplay(last))
        update(scene.copy(nodes = emptyList()))
        change(4f)
        change(5f)
        change(6f)
        assertFalse(plan.mayDisplay(last))
        val active = plan.take().single()
        update(scene.copy(nodes = listOf(cube.copy(mesh = mesh.copy(indices = mesh.indices.copyOf())))))
        change(7f)
        change(8f)
        assertFalse(plan.mayDisplay(active))
    }

    @Test fun oneStrokeSamplePerJobDoesNotStarveTheViewport() {
        fun change(value: Float) {
            val edited = mesh.copy(vertices = mesh.vertices.copyOf().also { it[0] = value })
            update(scene.copy(nodes = listOf(cube.copy(mesh = edited))))
        }
        change(1f)
        val first = plan.take()
        change(2f)
        assertFalse(plan.mayDisplay(first.single()))
        plan.recordCompletion(first)
        val second = plan.take()
        change(3f)
        assertTrue(plan.mayDisplay(second.single()))
        plan.recordCompletion(second)
        val last = plan.take().single()
        assertTrue(plan.current(last))
        assertFalse(plan.mayDisplay(second.single()))
    }
}
