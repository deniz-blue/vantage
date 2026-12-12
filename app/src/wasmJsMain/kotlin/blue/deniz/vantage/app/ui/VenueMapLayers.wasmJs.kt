package blue.deniz.vantage.app.ui

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.JsonArrayBuilder

private fun JsonObjectBuilder.putFromProperty(key: String, property: String) {
    putJsonArray(key) {
        add("get")
        add(property)
    }
}

private fun JsonArrayBuilder.addLayer(
    name: String,
    type: String,
    shape: String,
    layout: JsonObjectBuilder.() -> Unit = {},
    paint: JsonObjectBuilder.() -> Unit,
) {
    addJsonObject {
        put("id", "${VenueDrawing.SOURCE_ID}-$name")
        put("type", type)
        put("source", VenueDrawing.SOURCE_ID)
        putJsonArray("filter") {
            add("==")
            add(buildJsonArray { add("get"); add(VenueDrawing.SHAPE) })
            add(shape)
        }
        putJsonObject("layout", layout)
        putJsonObject("paint", paint)
    }
}

private fun JsonObjectBuilder.putStroke(width: Float) {
    putFromProperty("line-color", VenueDrawing.STROKE)
    put("line-width", width)
}

private fun venueLayersJson(): String = buildJsonArray {
    addLayer("areas", "fill", VenueDrawing.AREA) {
        putFromProperty("fill-color", VenueDrawing.FILL)
        put("fill-opacity", VenueDrawing.FILL_OPACITY)
        put("fill-antialias", false)
    }
    addLayer("outlines", "line", VenueDrawing.AREA) { putStroke(VenueDrawing.OUTLINE_WIDTH) }
    addLayer("dashes", "line", VenueDrawing.DASHED) {
        putStroke(VenueDrawing.OUTLINE_WIDTH)
        putJsonArray("line-dasharray") {
            add(VenueDrawing.DASH_LENGTH)
            add(VenueDrawing.DASH_GAP)
        }
    }
    addLayer(
        "lines", "line", VenueDrawing.LINE,
        layout = {
            put("line-cap", "round")
            put("line-join", "round")
        },
    ) { putStroke(VenueDrawing.LINE_WIDTH) }
    addLayer("spots", "circle", VenueDrawing.SPOT) {
        putFromProperty("circle-color", VenueDrawing.FILL)
        put("circle-radius", VenueDrawing.SPOT_RADIUS)
        putFromProperty("circle-stroke-color", VenueDrawing.STROKE)
        put("circle-stroke-width", VenueDrawing.SPOT_OUTLINE)
    }
    addNameLayer("line-names", VenueDrawing.LINE_LABEL) {
        put("symbol-placement", "line-center")
        putJsonArray("text-offset") {
            add(0f)
            add(VenueDrawing.LINE_TEXT_OFFSET_EMS)
        }
    }
    addNameLayer("spot-names", VenueDrawing.SPOT_LABEL) {
        put("text-anchor", "top")
        putJsonArray("text-offset") {
            add(0f)
            add(VenueDrawing.SPOT_TEXT_OFFSET_EMS)
        }
    }
    addNameLayer("names", VenueDrawing.LABEL)
}.toString()

private fun JsonArrayBuilder.addNameLayer(name: String, shape: String, placement: JsonObjectBuilder.() -> Unit = {}) {
    addLayer(
        name, "symbol", shape,
        layout = {
            putFromProperty("text-field", VenueDrawing.TEXT)
            putJsonArray("text-font") { add(VenueDrawing.TEXT_FONT) }
            put("text-size", VenueDrawing.TEXT_SIZE)
            put("text-max-width", VenueDrawing.TEXT_MAX_WIDTH_EMS)
            placement()
        },
    ) {
        put("text-color", VenueDrawing.TEXT_COLOR)
        put("text-halo-color", VenueDrawing.TEXT_HALO_COLOR)
        put("text-halo-width", VenueDrawing.TEXT_HALO)
    }
}

private fun addSourceWithLayers(map: MapLibreMap, sourceId: String, emptyData: String, layers: String): Unit = js("""{
    map.addSource(sourceId, { type: 'geojson', data: JSON.parse(emptyData) });
    JSON.parse(layers).forEach(layer => map.addLayer(layer));
}""")

internal fun addVenueLayers(map: MapLibreMap) =
    addSourceWithLayers(map, VenueDrawing.SOURCE_ID, VenueDrawing.EMPTY, venueLayersJson())
