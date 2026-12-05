package com.santiifm.milou.store.stage3d

import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.IndexBuffer
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.VertexBuffer
import com.google.android.filament.VertexBuffer.AttributeType
import com.google.android.filament.VertexBuffer.VertexAttribute
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

/**
 * A [MeshData] on the GPU: one vertex buffer (positions, tangent frames, UV0 = UV1, colours; the ubershaders read all
 * three) and one index buffer, its groups as index ranges. Shared by every entity that shows the same shape.
 */
class GpuMesh private constructor(
    val vb: VertexBuffer,
    val ib: IndexBuffer,
    /** (group, first index, index count) of each non-empty group, in group order. */
    val ranges: List<IntArray>,
    val bounds: Box,
) {
    fun destroy(engine: Engine) {
        engine.destroyVertexBuffer(vb)
        engine.destroyIndexBuffer(ib)
    }

    /**
     * Makes [entity] a renderable showing this mesh: each group with its material from [materials] (a group without
     * one is left out). Blended things ([blended]) draw after the solids and neither cast nor receive shadows.
     */
    fun renderable(engine: Engine, entity: Int, materials: Map<Int, MaterialInstance>, blended: Boolean = false, shadows: Boolean = !blended) {
        val used = ranges.filter { it[0] in materials }
        val b = RenderableManager.Builder(used.size).boundingBox(bounds).culling(true)
            .castShadows(shadows).receiveShadows(shadows)
        used.forEachIndexed { i, (group, first, count) ->
            b.geometry(i, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, first, count)
            b.material(i, materials.getValue(group))
        }
        if (blended) b.priority(6)
        b.build(engine, entity)
    }

    companion object {
        /**
         * Whether a print's v runs up instead of down in Filament's sampling. The builders put v = 0 at the top of
         * the bitmap (Filament samples the first row of an upload at v = 0); if a device shows the prints upside
         * down, this one switch turns them all. Checked on the Thor with the kit viewer.
         */
        const val FLIP_V = false

        fun upload(engine: Engine, mesh: MeshData): GpuMesh {
            val n = mesh.vertexCount
            require(n in 1..65535) { "mesh needs 1..65535 vertices for 16-bit indices: $n" }
            fun floats(a: FloatArray) = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).also {
                it.asFloatBuffer().put(a)
            }
            val uvs = mesh.uvs().also { if (FLIP_V) for (i in 1 until it.size step 2) it[i] = 1f - it[i] }
            val col = mesh.colors()
            val cb = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
            for (v in col) cb.put((v.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte())
            cb.flip()
            val vb = VertexBuffer.Builder()
                .bufferCount(4)
                .vertexCount(n)
                .attribute(VertexAttribute.POSITION, 0, AttributeType.FLOAT3, 0, 12)
                .attribute(VertexAttribute.TANGENTS, 1, AttributeType.FLOAT4, 0, 16)
                .attribute(VertexAttribute.UV0, 2, AttributeType.FLOAT2, 0, 8)
                .attribute(VertexAttribute.UV1, 2, AttributeType.FLOAT2, 0, 8)
                .attribute(VertexAttribute.COLOR, 3, AttributeType.UBYTE4, 0, 4)
                .normalized(VertexAttribute.COLOR)
                .build(engine)
            vb.setBufferAt(engine, 0, floats(mesh.positions()))
            vb.setBufferAt(engine, 1, floats(mesh.tangents()))
            vb.setBufferAt(engine, 2, floats(uvs))
            vb.setBufferAt(engine, 3, cb)
            val ranges = ArrayList<IntArray>()
            var total = 0
            for (g in 0 until MeshData.MAX_GROUPS) {
                val c = mesh.indices(g).size
                if (c == 0) continue
                ranges += intArrayOf(g, total, c)
                total += c
            }
            val ibuf = ByteBuffer.allocateDirect(total * 2).order(ByteOrder.nativeOrder())
            val sb = ibuf.asShortBuffer()
            for (g in 0 until MeshData.MAX_GROUPS) for (i in mesh.indices(g)) sb.put(i.toShort())
            val ib = IndexBuffer.Builder().indexCount(total).bufferType(IndexBuffer.Builder.IndexType.USHORT).build(engine)
            ib.setBuffer(engine, ibuf)
            val lo = mesh.boundsMin(); val hi = mesh.boundsMax()
            val box = Box(
                (lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, (lo[2] + hi[2]) / 2,
                max(0.001f, (hi[0] - lo[0]) / 2), max(0.001f, (hi[1] - lo[1]) / 2), max(0.001f, (hi[2] - lo[2]) / 2),
            )
            return GpuMesh(vb, ib, ranges, box)
        }
    }
}
