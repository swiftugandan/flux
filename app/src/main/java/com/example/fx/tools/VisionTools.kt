package com.example.fx.tools

import android.graphics.BitmapFactory
import com.example.data.local.CapabilityTrustLevel
import com.example.fx.FxParamSpec
import com.example.fx.FxParamType
import com.example.fx.FxRichCard
import com.example.fx.FxTool
import com.example.fx.FxToolContext
import com.example.fx.FxToolResult
import com.example.fx.FxToolSchema
import org.json.JSONObject
import java.io.File

fun createVisionTools(): List<FxTool> = listOf(
    object : FxTool {
        override val name = "vision_highlight_insight"
        override val packId = "vision"
        override val friendlyTitle = "Photo highlight card"
        override val activeNarration = "Examining your photo…"
        override val description = "Present a crisp visual insight card summarizing key findings from an attached photo (including its resolution and extracted takeaway)."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("title", FxParamType.STRING, "Short headline for what was spotted in the photo"),
                FxParamSpec("detail", FxParamType.STRING, "Key takeaway, extracted text, or visual summary")
            )
        )
        override val idempotent = true
        override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            val title = args.optString("title").trim().ifBlank { "Photo Insight" }
            val detail = args.optString("detail").trim()
            val path = context.attachmentImagePath
            val dims = if (path != null && File(path).exists()) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, opts)
                "${opts.outWidth} × ${opts.outHeight}px"
            } else {
                "Attached image"
            }
            return FxToolResult(
                outputJson = JSONObject()
                    .put("highlighted", true)
                    .put("dimensions", dims),
                richCard = FxRichCard.PhotoInsightCard(
                    title = title,
                    detail = detail
                ),
                completedNarration = "Highlighted photo insight"
            )
        }
    }
)
