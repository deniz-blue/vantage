package blue.deniz.vantage.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.maplibre.compose.expressions.dsl.asString
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.convertToColor
import org.maplibre.compose.expressions.dsl.eq
import org.maplibre.compose.expressions.dsl.feature
import org.maplibre.compose.expressions.dsl.format
import org.maplibre.compose.expressions.dsl.textOffset
import org.maplibre.compose.expressions.dsl.span
import org.maplibre.compose.expressions.value.LineCap
import org.maplibre.compose.expressions.value.LineJoin
import org.maplibre.compose.expressions.value.SymbolAnchor
import org.maplibre.compose.expressions.value.SymbolPlacement
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.layers.FillLayer
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.layers.SymbolLayer
import org.maplibre.compose.util.MaplibreComposable
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberGeoJsonSource

private fun isDrawnAs(shape: String) = feature[VenueDrawing.SHAPE].asString() eq const(shape)

private fun colorFrom(property: String) = feature[property].convertToColor()

private fun colorOf(hex: String) = Color(0xFF000000 or hex.removePrefix("#").toLong(16))

@Composable
@MaplibreComposable
internal fun VenueMapLayers(drawing: String) {
    val source = rememberGeoJsonSource(GeoJsonData.JsonString(drawing))
    val id = VenueDrawing.SOURCE_ID
    FillLayer(
        id = "$id-areas",
        source = source,
        filter = isDrawnAs(VenueDrawing.AREA),
        color = colorFrom(VenueDrawing.FILL),
        opacity = const(VenueDrawing.FILL_OPACITY),
        antialias = const(false),
    )
    LineLayer(
        id = "$id-outlines",
        source = source,
        filter = isDrawnAs(VenueDrawing.AREA),
        color = colorFrom(VenueDrawing.STROKE),
        width = const(VenueDrawing.OUTLINE_WIDTH.dp),
    )
    LineLayer(
        id = "$id-dashes",
        source = source,
        filter = isDrawnAs(VenueDrawing.DASHED),
        color = colorFrom(VenueDrawing.STROKE),
        width = const(VenueDrawing.OUTLINE_WIDTH.dp),
        dasharray = const(listOf(VenueDrawing.DASH_LENGTH, VenueDrawing.DASH_GAP)),
    )
    LineLayer(
        id = "$id-lines",
        source = source,
        filter = isDrawnAs(VenueDrawing.LINE),
        color = colorFrom(VenueDrawing.STROKE),
        width = const(VenueDrawing.LINE_WIDTH.dp),
        cap = const(LineCap.Round),
        join = const(LineJoin.Round),
    )
    CircleLayer(
        id = "$id-spots",
        source = source,
        filter = isDrawnAs(VenueDrawing.SPOT),
        color = colorFrom(VenueDrawing.FILL),
        radius = const(VenueDrawing.SPOT_RADIUS.dp),
        strokeColor = colorFrom(VenueDrawing.STROKE),
        strokeWidth = const(VenueDrawing.SPOT_OUTLINE.dp),
    )
    SymbolLayer(
        id = "$id-line-names",
        source = source,
        filter = isDrawnAs(VenueDrawing.LINE_LABEL),
        placement = const(SymbolPlacement.LineCenter),
        textField = format(span(feature[VenueDrawing.TEXT].asString())),
        textFont = const(listOf(VenueDrawing.TEXT_FONT)),
        textSize = const(VenueDrawing.TEXT_SIZE.sp),
        textOffset = textOffset(0f.em, VenueDrawing.LINE_TEXT_OFFSET_EMS.em),
        textColor = const(colorOf(VenueDrawing.TEXT_COLOR)),
        textHaloColor = const(colorOf(VenueDrawing.TEXT_HALO_COLOR)),
        textHaloWidth = const(VenueDrawing.TEXT_HALO.dp),
    )
    SymbolLayer(
        id = "$id-spot-names",
        source = source,
        filter = isDrawnAs(VenueDrawing.SPOT_LABEL),
        textField = format(span(feature[VenueDrawing.TEXT].asString())),
        textFont = const(listOf(VenueDrawing.TEXT_FONT)),
        textSize = const(VenueDrawing.TEXT_SIZE.sp),
        textMaxWidth = const(VenueDrawing.TEXT_MAX_WIDTH_EMS.em),
        textAnchor = const(SymbolAnchor.Top),
        textOffset = textOffset(0f.em, VenueDrawing.SPOT_TEXT_OFFSET_EMS.em),
        textColor = const(colorOf(VenueDrawing.TEXT_COLOR)),
        textHaloColor = const(colorOf(VenueDrawing.TEXT_HALO_COLOR)),
        textHaloWidth = const(VenueDrawing.TEXT_HALO.dp),
    )
    SymbolLayer(
        id = "$id-names",
        source = source,
        filter = isDrawnAs(VenueDrawing.LABEL),
        textField = format(span(feature[VenueDrawing.TEXT].asString())),
        textFont = const(listOf(VenueDrawing.TEXT_FONT)),
        textSize = const(VenueDrawing.TEXT_SIZE.sp),
        textMaxWidth = const(VenueDrawing.TEXT_MAX_WIDTH_EMS.em),
        textColor = const(colorOf(VenueDrawing.TEXT_COLOR)),
        textHaloColor = const(colorOf(VenueDrawing.TEXT_HALO_COLOR)),
        textHaloWidth = const(VenueDrawing.TEXT_HALO.dp),
    )
}
