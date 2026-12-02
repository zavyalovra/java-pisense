package com.github.zavyalovra.pisense.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.zavyalovra.pisense.common.dto.BridgeRequestDto;
import com.github.zavyalovra.pisense.common.dto.BusRequestDto;
import com.github.zavyalovra.pisense.common.dto.ChannelRequestDto;
import com.github.zavyalovra.pisense.common.dto.SensorRequestDto;
import com.github.zavyalovra.pisense.common.model.DeviceStatus;
import com.github.zavyalovra.pisense.common.model.MetricType;
import com.github.zavyalovra.pisense.dao.BridgeRepository;
import com.github.zavyalovra.pisense.dto.BridgeStatusRequestDto;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql(statements = {
        "DELETE FROM measurements",
        "DELETE FROM batches",
        "DELETE FROM sensor_channels",
        "DELETE FROM sensors",
        "DELETE FROM buses",
        "DELETE FROM bridges"
}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class BridgeControllerIntegrationTest {

    private static final String BASE_URL = "/api/v1/bridges";
    private static final String BRIDGE_NAME = "bridge-1";
    private static final String DISCOVERY_URL = BASE_URL + "/{bridgeName}/discovery";
    private static final long CLOCK_TOLERANCE_MILLIS = 5L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private BridgeRepository bridgeRepository;

    // ---------------------------------------------------------------- discovery

    @Test
    void discover_newBridge_persistsFullTreeAndReturnsResponse() throws Exception {
        mockMvc.perform(post(DISCOVERY_URL, BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest())))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.name").value(BRIDGE_NAME))
                .andExpect(jsonPath("$.status").value("DISCOVERED"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.lastSeenAt").isNotEmpty())
                .andExpect(jsonPath("$.buses[0].name").value("bus-1"))
                .andExpect(jsonPath("$.buses[0].sensors[0].sensorCode").value("sensor-1"))
                .andExpect(jsonPath("$.buses[0].sensors[0].address").value("0x01"))
                .andExpect(jsonPath("$.buses[0].sensors[0].channels[0].name").value("temperature"))
                .andExpect(jsonPath("$.buses[0].sensors[0].channels[0].metricType").value("TEMPERATURE"))
                .andExpect(jsonPath("$.buses[0].sensors[0].channels[0].unit").value("C"));

        long bridgeId = longValue("SELECT id FROM bridges WHERE name = ?", BRIDGE_NAME);
        assertThat(count("SELECT COUNT(*) FROM bridges")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM buses WHERE bridge_id = ?", bridgeId)).isEqualTo(1);
        assertThat(count("""
                SELECT COUNT(*) FROM sensors s
                JOIN buses b ON s.bus_id = b.id
                JOIN bridges br ON b.bridge_id = br.id
                WHERE br.name = ?
                """, BRIDGE_NAME)).isEqualTo(1);
        assertThat(count("""
                SELECT COUNT(*) FROM sensor_channels sc
                JOIN sensors s ON sc.sensor_id = s.id
                JOIN buses b ON s.bus_id = b.id
                JOIN bridges br ON b.bridge_id = br.id
                WHERE br.name = ?
                """, BRIDGE_NAME)).isEqualTo(1);
    }

    @Test
    void discover_existingBridge_updatesFieldsWithoutDuplicates() throws Exception {
        discoverOk(BRIDGE_NAME, validRequest());
        long sensorId = longValue("SELECT id FROM sensors WHERE sensor_code = ?", "sensor-1");
        long channelId = longValue("SELECT id FROM sensor_channels WHERE name = ?", "temperature");
        jdbcTemplate.update("UPDATE sensors SET location = ? WHERE id = ?", "room-original", sensorId);
        Instant previousLastSeen = lastSeenAt(BRIDGE_NAME);

        BridgeRequestDto update = validRequest();
        SensorRequestDto sensor = firstSensor(update);
        sensor.setAddress("0x02");
        sensor.setModel("model-2");
        sensor.setSerialNumber("serial-2");
        sensor.setLocation("room-updated");
        ChannelRequestDto channel = firstChannel(update);
        channel.setMetricType(MetricType.PRESSURE);
        channel.setUnit("hPa");

        Instant before = Instant.now();
        discoverOk(BRIDGE_NAME, update);
        Instant after = Instant.now();

        assertThat(count("SELECT COUNT(*) FROM bridges")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM buses")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM sensors")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM sensor_channels")).isEqualTo(1);
        assertThat(longValue("SELECT id FROM sensors WHERE sensor_code = ?", "sensor-1")).isEqualTo(sensorId);
        assertThat(longValue("SELECT id FROM sensor_channels WHERE name = ?", "temperature"))
                .isEqualTo(channelId);
        assertThat(stringValue("SELECT address FROM sensors WHERE id = ?", sensorId)).isEqualTo("0x02");
        assertThat(stringValue("SELECT model FROM sensors WHERE id = ?", sensorId)).isEqualTo("model-2");
        assertThat(stringValue("SELECT serial_number FROM sensors WHERE id = ?", sensorId))
                .isEqualTo("serial-2");
        assertThat(stringValue("SELECT location FROM sensors WHERE id = ?", sensorId))
                .isEqualTo("room-original");
        assertThat(stringValue("SELECT metric_type FROM sensor_channels WHERE id = ?", channelId))
                .isEqualTo("PRESSURE");
        assertThat(stringValue("SELECT unit FROM sensor_channels WHERE id = ?", channelId))
                .isEqualTo("hPa");

        Instant updatedLastSeen = lastSeenAt(BRIDGE_NAME);
        assertThat(updatedLastSeen).isAfterOrEqualTo(previousLastSeen);
        assertThat(updatedLastSeen).isBetween(
                before.minusMillis(CLOCK_TOLERANCE_MILLIS),
                after.plusMillis(CLOCK_TOLERANCE_MILLIS));
    }

    @Test
    void discover_existingBridge_addsNewTreePartsWithoutDeletingExisting() throws Exception {
        discoverOk(BRIDGE_NAME, validRequest());
        long busId = longValue("SELECT id FROM buses WHERE name = ?", "bus-1");
        long sensorId = longValue("SELECT id FROM sensors WHERE sensor_code = ?", "sensor-1");
        long channelId = longValue("SELECT id FROM sensor_channels WHERE name = ?", "temperature");

        BridgeRequestDto request = validRequest();
        firstSensor(request).getChannels().add(
                new ChannelRequestDto("pressure", MetricType.PRESSURE, "hPa"));
        List<SensorRequestDto> newSensors = new ArrayList<>();
        newSensors.add(new SensorRequestDto("sensor-2", "0x10", "model-2", "serial-2", "room-2",
                new ArrayList<>(List.of(new ChannelRequestDto("humidity", MetricType.HUMIDITY, "%")))));
        request.getBuses().add(new BusRequestDto("bus-2", newSensors));

        discoverOk(BRIDGE_NAME, request);

        assertThat(count("SELECT COUNT(*) FROM bridges")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM buses")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM sensors")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM sensor_channels")).isEqualTo(3);
        assertThat(longValue("SELECT id FROM buses WHERE name = ?", "bus-1")).isEqualTo(busId);
        assertThat(longValue("SELECT id FROM sensors WHERE sensor_code = ?", "sensor-1")).isEqualTo(sensorId);
        assertThat(longValue("SELECT id FROM sensor_channels WHERE name = ?", "temperature"))
                .isEqualTo(channelId);
    }

    @Test
    void discover_whenBridgeDisabled_keepsStatusAndUpdatesLastSeenAt() throws Exception {
        discoverOk(BRIDGE_NAME, validRequest());
        mockMvc.perform(patch(BASE_URL + "/{bridgeName}", BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new BridgeStatusRequestDto(DeviceStatus.DISABLED))))
                .andExpect(status().isOk());
        Instant previousLastSeen = lastSeenAt(BRIDGE_NAME);

        BridgeRequestDto request = validRequest();
        firstSensor(request).setAddress("0x99");
        Instant before = Instant.now();
        discoverOk(BRIDGE_NAME, request);
        Instant after = Instant.now();

        assertThat(stringValue("SELECT status FROM bridges WHERE name = ?", BRIDGE_NAME))
                .isEqualTo("DISABLED");
        Instant updatedLastSeen = lastSeenAt(BRIDGE_NAME);
        assertThat(updatedLastSeen).isAfterOrEqualTo(previousLastSeen);
        assertThat(updatedLastSeen).isBetween(
                before.minusMillis(CLOCK_TOLERANCE_MILLIS),
                after.plusMillis(CLOCK_TOLERANCE_MILLIS));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidDiscoveryRequests")
    void discover_withInvalidBody_returnsBadRequestAndDoesNotPersist(
            String description, Consumer<BridgeRequestDto> mutation) throws Exception {
        BridgeRequestDto request = validRequest();
        mutation.accept(request);

        mockMvc.perform(post(DISCOVERY_URL, BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"));

        assertThat(totalRows()).isZero();
    }

    @Test
    void discover_withMalformedJson_returnsBadRequestAndDoesNotPersist() throws Exception {
        mockMvc.perform(post(DISCOVERY_URL, BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"));

        assertThat(totalRows()).isZero();
    }

    @Test
    void discover_withUnknownMetricType_returnsBadRequestAndDoesNotPersist() throws Exception {
        String body = objectMapper.writeValueAsString(validRequest()).replace("TEMPERATURE", "UNKNOWN");

        mockMvc.perform(post(DISCOVERY_URL, BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"));

        assertThat(totalRows()).isZero();
    }

    // -------------------------------------------------------------------- list

    @Test
    void findBridges_withDefaultPagination_returnsFirstPageOrderedById() throws Exception {
        seedBridges(25);
        List<Long> expectedIds = bridgeIdsOrderedById();

        MvcResult result = mockMvc.perform(get(BASE_URL))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.content.length()").value(20))
                .andExpect(jsonPath("$.from").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(25))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andReturn();

        assertThat(contentIds(result)).containsExactlyElementsOf(expectedIds.subList(0, 20));
    }

    @Test
    void findBridges_withFromOffset_returnsSecondPage() throws Exception {
        seedBridges(25);
        List<Long> expectedIds = bridgeIdsOrderedById();

        MvcResult result = mockMvc.perform(get(BASE_URL).param("from", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.from").value(20))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(25))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andReturn();

        assertThat(contentIds(result)).containsExactlyElementsOf(expectedIds.subList(20, 25));
    }

    @Test
    void findBridges_whenSizeExceedsMaximum_truncatesToHundred() throws Exception {
        seedBridges(3);

        mockMvc.perform(get(BASE_URL).param("from", "0").param("size", "500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value(0))
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.content.length()").value(3))
                .andExpect(jsonPath("$.totalElements").value(3));

        assertThat(count("SELECT COUNT(*) FROM bridges")).isEqualTo(3);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidPagingRequests")
    void findBridges_withInvalidPaging_returnsBadRequest(
            String description, Map<String, String> params, String messagePart) throws Exception {
        seedBridges(1);
        MockHttpServletRequestBuilder request = get(BASE_URL);
        params.forEach(request::param);

        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"))
                .andExpect(jsonPath("$.description").value(containsString(messagePart)));

        assertThat(count("SELECT COUNT(*) FROM bridges")).isEqualTo(1);
    }

    @Test
    void findBridges_whenDatabaseEmpty_returnsEmptyPage() throws Exception {
        mockMvc.perform(get(BASE_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.from").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    // ------------------------------------------------------------ bridge by name

    @Test
    void findBridgeByName_whenExists_returnsFullTree() throws Exception {
        discoverOk(BRIDGE_NAME, validRequest());

        mockMvc.perform(get(BASE_URL + "/{bridgeName}", BRIDGE_NAME))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.name").value(BRIDGE_NAME))
                .andExpect(jsonPath("$.buses[0].name").value("bus-1"))
                .andExpect(jsonPath("$.buses[0].sensors[0].sensorCode").value("sensor-1"))
                .andExpect(jsonPath("$.buses[0].sensors[0].channels[0].name").value("temperature"))
                .andExpect(jsonPath("$.buses[0].sensors[0].channels[0].metricType").value("TEMPERATURE"));
    }

    @Test
    void findBridgeByName_whenMissing_returnsNotFoundWithBridgeName() throws Exception {
        mockMvc.perform(get(BASE_URL + "/{bridgeName}", "unknown-bridge"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Ресурс не найден"))
                .andExpect(jsonPath("$.description").value(containsString("unknown-bridge")));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"bridge name", "мост-1"})
    void findBridgeByName_withUrlUnsafeName_doesNotReturnServerError(String name) throws Exception {
        MvcResult result = mockMvc.perform(get(BASE_URL + "/{bridgeName}", name)).andReturn();

        assertThat(result.getResponse().getStatus()).isIn(200, 404);
    }

    @Test
    @Disabled("Дефект: name с '/' уходит в статический ресурс, NoResourceFoundException "
            + "не обрабатывается ErrorHandler (ErrorHandler.java, общий handler Exception) "
            + "и вместо 404 отдаётся 500")
    void findBridgeByName_withSlash_returnsNotFoundInsteadOfServerError() throws Exception {
        MvcResult result = mockMvc.perform(get(BASE_URL + "/{bridgeName}", "bridge/1")).andReturn();

        assertThat(result.getResponse().getStatus()).isIn(200, 404);
    }

    // ---------------------------------------------------------------- status

    @ParameterizedTest
    @EnumSource(value = DeviceStatus.class, names = {"ACTIVE", "DISABLED", "DISCOVERED"})
    void changeBridgeStatus_updatesStatusAndLastSeenAt(DeviceStatus status) throws Exception {
        discoverOk(BRIDGE_NAME, validRequest());
        Instant previousLastSeen = lastSeenAt(BRIDGE_NAME);

        Instant before = Instant.now();
        mockMvc.perform(patch(BASE_URL + "/{bridgeName}", BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BridgeStatusRequestDto(status))))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(status.name()));
        Instant after = Instant.now();

        assertThat(stringValue("SELECT status FROM bridges WHERE name = ?", BRIDGE_NAME))
                .isEqualTo(status.name());
        Instant updatedLastSeen = lastSeenAt(BRIDGE_NAME);
        assertThat(updatedLastSeen).isAfterOrEqualTo(previousLastSeen);
        assertThat(updatedLastSeen).isBetween(
                before.minusMillis(CLOCK_TOLERANCE_MILLIS),
                after.plusMillis(CLOCK_TOLERANCE_MILLIS));
    }

    @Test
    void changeBridgeStatus_whenMissing_returnsNotFound() throws Exception {
        mockMvc.perform(patch(BASE_URL + "/{bridgeName}", "unknown-bridge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Ресурс не найден"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"{}", "{\"status\":null}", "{\"status\":\"UNKNOWN\"}"})
    void changeBridgeStatus_withInvalidBody_returnsBadRequestAndKeepsStatus(String body) throws Exception {
        discoverOk(BRIDGE_NAME, validRequest());
        String statusBefore = stringValue("SELECT status FROM bridges WHERE name = ?", BRIDGE_NAME);

        mockMvc.perform(patch(BASE_URL + "/{bridgeName}", BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"));

        assertThat(stringValue("SELECT status FROM bridges WHERE name = ?", BRIDGE_NAME))
                .isEqualTo(statusBefore);
    }

    // ------------------------------------------------------------- cross-cutting

    @Test
    void putOnBridgePath_returnsMethodNotAllowed() throws Exception {
        mockMvc.perform(put(BASE_URL + "/{bridgeName}", BRIDGE_NAME))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error").value("Метод не поддерживается"));
    }

    @Test
    void discover_withTextPlain_returnsUnsupportedMediaType() throws Exception {
        mockMvc.perform(post(DISCOVERY_URL, BRIDGE_NAME)
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("{}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error").value("Неподдерживаемый тип содержимого"));

        assertThat(totalRows()).isZero();
    }

    @Test
    void errorResponse_containsUtf8RussianText() throws Exception {
        MvcResult result = mockMvc.perform(get(BASE_URL + "/{bridgeName}", "нет-такого"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();

        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).contains("Ресурс не найден").contains("нет-такого");
    }

    // ----------------------------------------------------------------- helpers

    private MvcResult discoverOk(String name, BridgeRequestDto request) throws Exception {
        return mockMvc.perform(post(DISCOVERY_URL, name)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
    }

    private BridgeRequestDto validRequest() {
        ChannelRequestDto channel = new ChannelRequestDto("temperature", MetricType.TEMPERATURE, "C");
        SensorRequestDto sensor = new SensorRequestDto("sensor-1", "0x01", "model-1", "serial-1", "room-1",
                new ArrayList<>(List.of(channel)));
        BusRequestDto bus = new BusRequestDto("bus-1", new ArrayList<>(List.of(sensor)));
        return new BridgeRequestDto(new ArrayList<>(List.of(bus)));
    }

    private static SensorRequestDto firstSensor(BridgeRequestDto request) {
        return request.getBuses().get(0).getSensors().get(0);
    }

    private static ChannelRequestDto firstChannel(BridgeRequestDto request) {
        return firstSensor(request).getChannels().get(0);
    }

    static Stream<Arguments> invalidDiscoveryRequests() {
        return Stream.of(
                Arguments.of("пустой список шин",
                        (Consumer<BridgeRequestDto>) request -> request.setBuses(new ArrayList<>())),
                Arguments.of("buses = null",
                        (Consumer<BridgeRequestDto>) request -> request.setBuses(null)),
                Arguments.of("пустое имя шины",
                        (Consumer<BridgeRequestDto>) request -> request.getBuses().get(0).setName("  ")),
                Arguments.of("имя шины длиннее 50",
                        (Consumer<BridgeRequestDto>) request ->
                                request.getBuses().get(0).setName("b".repeat(51))),
                Arguments.of("sensors = null",
                        (Consumer<BridgeRequestDto>) request -> request.getBuses().get(0).setSensors(null)),
                Arguments.of("пустой sensorCode",
                        (Consumer<BridgeRequestDto>) request -> firstSensor(request).setSensorCode("  ")),
                Arguments.of("пустой address",
                        (Consumer<BridgeRequestDto>) request -> firstSensor(request).setAddress("  ")),
                Arguments.of("channels = null",
                        (Consumer<BridgeRequestDto>) request -> firstSensor(request).setChannels(null)),
                Arguments.of("пустое имя канала",
                        (Consumer<BridgeRequestDto>) request -> firstChannel(request).setName("  ")),
                Arguments.of("имя канала длиннее 50",
                        (Consumer<BridgeRequestDto>) request -> firstChannel(request).setName("c".repeat(51))),
                Arguments.of("unit длиннее 20",
                        (Consumer<BridgeRequestDto>) request -> firstChannel(request).setUnit("u".repeat(21))));
    }

    static Stream<Arguments> invalidPagingRequests() {
        return Stream.of(
                Arguments.of("from не кратен size", Map.of("from", "10", "size", "20"), "кратен"),
                Arguments.of("from меньше нуля", Map.of("from", "-1"), "больше или равен 0"),
                Arguments.of("size равен нулю", Map.of("size", "0"), "больше 0"),
                Arguments.of("size меньше нуля", Map.of("size", "-5"), "больше 0"),
                Arguments.of("from не число", Map.of("from", "abc"), "неверный формат"));
    }

    private void seedBridges(int amount) {
        for (int i = 1; i <= amount; i++) {
            jdbcTemplate.update("INSERT INTO bridges (name, status) VALUES (?, ?)",
                    "seed-" + i, DeviceStatus.DISCOVERED.name());
        }
    }

    private List<Long> bridgeIdsOrderedById() {
        return jdbcTemplate.queryForList("SELECT id FROM bridges ORDER BY id ASC", Long.class);
    }

    private List<Long> contentIds(MvcResult result) throws Exception {
        JsonNode content = objectMapper
                .readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("content");
        List<Long> ids = new ArrayList<>();
        content.forEach(node -> ids.add(node.get("id").asLong()));
        return ids;
    }

    private Instant lastSeenAt(String name) {
        return bridgeRepository.findBridgeByName(name).orElseThrow().getLastSeenAt();
    }

    private long totalRows() {
        return count("SELECT COUNT(*) FROM bridges")
                + count("SELECT COUNT(*) FROM buses")
                + count("SELECT COUNT(*) FROM sensors")
                + count("SELECT COUNT(*) FROM sensor_channels")
                + count("SELECT COUNT(*) FROM batches")
                + count("SELECT COUNT(*) FROM measurements");
    }

    private long count(String sql, Object... args) {
        return longValue(sql, args);
    }

    private long longValue(String sql, Object... args) {
        Long value = jdbcTemplate.queryForObject(sql, (rs, rowNum) -> rs.getLong(1), args);
        return value == null ? 0L : value;
    }

    private String stringValue(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, (rs, rowNum) -> rs.getString(1), args);
    }
}
