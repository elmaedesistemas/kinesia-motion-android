package one.kinesia.motion

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

// The exercise JSON is shared with the iOS SDK, so it follows Swift's Codable layout:
// enums with values are {"case": {...}}, ranges are [low, high], whole numbers have no ".0".

/** Writes 30.0 as 30, like Swift's JSONEncoder. */
internal fun degrees(value: Double): JsonPrimitive =
    if (value % 1.0 == 0.0 && kotlin.math.abs(value) < 1e15) JsonPrimitive(value.toLong()) else JsonPrimitive(value)

internal object DegreesSerializer : KSerializer<Double> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("one.kinesia.motion.Degrees", PrimitiveKind.DOUBLE)

    override fun serialize(encoder: Encoder, value: Double) {
        if (encoder is JsonEncoder) encoder.encodeJsonElement(degrees(value)) else encoder.encodeDouble(value)
    }

    override fun deserialize(decoder: Decoder): Double = decoder.decodeDouble()
}

/** `0.0..30.0` as `[0, 30]`. */
internal object RangeSerializer : KSerializer<ClosedFloatingPointRange<Double>> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("one.kinesia.motion.Range")

    override fun serialize(encoder: Encoder, value: ClosedFloatingPointRange<Double>) {
        encoder.json().encodeJsonElement(JsonArray(listOf(degrees(value.start), degrees(value.endInclusive))))
    }

    override fun deserialize(decoder: Decoder): ClosedFloatingPointRange<Double> {
        val values = decoder.json().decodeJsonElement().jsonArray.map { it.jsonPrimitive.double }
        if (values.size != 2 || values[0] > values[1]) throw SerializationException("A range is [low, high]")
        return values[0]..values[1]
    }
}

/**
 * A sealed type written as a one-key object: `{"flexion": {"a": …}}`.
 * [cases] maps each JSON key to its subtype's serializer.
 */
internal abstract class KeyedSerializer<T : Any>(name: String) : KSerializer<T> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor(name)

    protected abstract fun encodeCase(value: T, json: Json): Pair<String, JsonElement>
    protected abstract fun decodeCase(key: String, body: JsonElement, json: Json): T?

    override fun serialize(encoder: Encoder, value: T) {
        val json = encoder.json()
        val (key, body) = encodeCase(value, json.json)
        json.encodeJsonElement(JsonObject(mapOf(key to body)))
    }

    override fun deserialize(decoder: Decoder): T {
        val json = decoder.json()
        val element = json.decodeJsonElement()
        val entry = (element as? JsonObject)?.entries?.singleOrNull()
            ?: throw SerializationException("Expected an object with one key in ${descriptor.serialName}, got $element")
        return decodeCase(entry.key, entry.value, json.json)
            ?: throw SerializationException("Unknown ${descriptor.serialName} '${entry.key}'")
    }
}

private fun Encoder.json(): JsonEncoder =
    this as? JsonEncoder ?: throw SerializationException("Kinesia exercises are JSON only")

private fun Decoder.json(): JsonDecoder =
    this as? JsonDecoder ?: throw SerializationException("Kinesia exercises are JSON only")
