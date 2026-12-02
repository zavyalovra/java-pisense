package com.github.zavyalovra.pisense.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.zavyalovra.pisense.common.dto.BusRequestDto;
import com.github.zavyalovra.pisense.common.dto.BusResponseDto;
import com.github.zavyalovra.pisense.common.dto.ChannelRequestDto;
import com.github.zavyalovra.pisense.common.dto.ChannelResponseDto;
import com.github.zavyalovra.pisense.common.dto.SensorRequestDto;
import com.github.zavyalovra.pisense.common.dto.SensorResponseDto;
import com.github.zavyalovra.pisense.common.dto.BridgeRequestDto;
import com.github.zavyalovra.pisense.common.model.DeviceStatus;
import com.github.zavyalovra.pisense.common.model.MetricType;
import com.github.zavyalovra.pisense.dto.BridgeResponseDto;
import com.github.zavyalovra.pisense.dto.BridgeShortResponseDto;
import com.github.zavyalovra.pisense.dto.BridgeStatusRequestDto;
import com.github.zavyalovra.pisense.dto.PageResponseDto;
import com.github.zavyalovra.pisense.exception.ErrorHandler;
import com.github.zavyalovra.pisense.exception.NotFoundException;
import com.github.zavyalovra.pisense.service.BridgeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BridgeController.class)
@Import(ErrorHandler.class)
class BridgeControllerTest {

    private static final String BASE_URL = "/api/v1/bridges";
    private static final String BRIDGE_NAME = "bridge-1";
    private static final String CREATED_AT = "2024-01-01T10:00:00Z";
    private static final String LAST_SEEN_AT = "2024-01-02T10:00:00Z";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private BridgeService bridgeService;

    @Test
    void discover_returnsBridgeResponseDto() throws Exception {
        given(bridgeService.discover(eq(BRIDGE_NAME), any())).willReturn(bridgeResponse());

        mockMvc.perform(post(BASE_URL + "/" + BRIDGE_NAME + "/discovery")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validDiscoveryRequest())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value(BRIDGE_NAME))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.createdAt").value(CREATED_AT))
                .andExpect(jsonPath("$.lastSeenAt").value(LAST_SEEN_AT))
                .andExpect(jsonPath("$.buses[0].name").value("bus-1"))
                .andExpect(jsonPath("$.buses[0].sensors[0].sensorCode").value("sensor-1"))
                .andExpect(jsonPath("$.buses[0].sensors[0].channels[0].name").value("temperature"));

        ArgumentCaptor<BridgeRequestDto> captor = ArgumentCaptor.forClass(BridgeRequestDto.class);
        verify(bridgeService).discover(eq(BRIDGE_NAME), captor.capture());
        assertThat(captor.getValue().getBuses()).hasSize(1);
        assertThat(captor.getValue().getBuses().get(0).getName()).isEqualTo("bus-1");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidDiscoveryBodies")
    void discover_withInvalidBody_returnsBadRequest(String description, String body) throws Exception {
        mockMvc.perform(post(BASE_URL + "/" + BRIDGE_NAME + "/discovery")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"));

        verifyNoInteractions(bridgeService);
    }

    @Test
    void discover_withMalformedJson_returnsBadRequest() throws Exception {
        mockMvc.perform(post(BASE_URL + "/" + BRIDGE_NAME + "/discovery")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"));

        verifyNoInteractions(bridgeService);
    }

    @Test
    void findBridges_withDefaultPaging_returnsPage() throws Exception {
        given(bridgeService.getAllBridge(0, 20)).willReturn(pageResponse(0L, 20));

        mockMvc.perform(get(BASE_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.content[0].name").value(BRIDGE_NAME))
                .andExpect(jsonPath("$.content[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.from").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));

        verify(bridgeService).getAllBridge(0, 20);
    }

    @Test
    void findBridges_withCustomPaging_returnsPage() throws Exception {
        given(bridgeService.getAllBridge(40, 20)).willReturn(pageResponse(40L, 20));

        mockMvc.perform(get(BASE_URL)
                        .param("from", "40")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value(40))
                .andExpect(jsonPath("$.size").value(20));

        verify(bridgeService).getAllBridge(40, 20);
    }

    @Test
    void findBridges_withInvalidPagingType_returnsBadRequest() throws Exception {
        mockMvc.perform(get(BASE_URL).param("from", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"));

        verifyNoInteractions(bridgeService);
    }

    @Test
    void findBridgesByName_returnsBridgeResponseDto() throws Exception {
        given(bridgeService.getBridgeByName(BRIDGE_NAME)).willReturn(bridgeResponse());

        mockMvc.perform(get(BASE_URL + "/" + BRIDGE_NAME))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value(BRIDGE_NAME))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.buses[0].name").value("bus-1"));

        verify(bridgeService).getBridgeByName(BRIDGE_NAME);
    }

    @Test
    void findBridgesByName_whenNotFound_returnsNotFound() throws Exception {
        given(bridgeService.getBridgeByName(BRIDGE_NAME))
                .willThrow(new NotFoundException("Bridge не найден"));

        mockMvc.perform(get(BASE_URL + "/" + BRIDGE_NAME))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Ресурс не найден"))
                .andExpect(jsonPath("$.description").value("Bridge не найден"));

        verify(bridgeService).getBridgeByName(BRIDGE_NAME);
    }

    @Test
    void changeBridgeStatus_returnsShortBridgeResponseDto() throws Exception {
        given(bridgeService.changeBridgeStatus(eq(BRIDGE_NAME), any()))
                .willReturn(bridgeShortResponse(DeviceStatus.DISABLED));

        mockMvc.perform(patch(BASE_URL + "/" + BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value(BRIDGE_NAME))
                .andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.createdAt").value(CREATED_AT))
                .andExpect(jsonPath("$.lastSeenAt").value(LAST_SEEN_AT));

        ArgumentCaptor<BridgeStatusRequestDto> captor = ArgumentCaptor.forClass(BridgeStatusRequestDto.class);
        verify(bridgeService).changeBridgeStatus(eq(BRIDGE_NAME), captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(DeviceStatus.DISABLED);
    }

    @Test
    void changeBridgeStatus_withNullStatus_returnsBadRequest() throws Exception {
        mockMvc.perform(patch(BASE_URL + "/" + BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"));

        verifyNoInteractions(bridgeService);
    }

    @Test
    void changeBridgeStatus_withMalformedJson_returnsBadRequest() throws Exception {
        mockMvc.perform(patch(BASE_URL + "/" + BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"));

        verifyNoInteractions(bridgeService);
    }

    @Test
    void changeBridgeStatus_whenNotFound_returnsNotFound() throws Exception {
        given(bridgeService.changeBridgeStatus(eq(BRIDGE_NAME), any()))
                .willThrow(new NotFoundException("Bridge не найден"));

        mockMvc.perform(patch(BASE_URL + "/" + BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Ресурс не найден"))
                .andExpect(jsonPath("$.description").value("Bridge не найден"));

        verify(bridgeService).changeBridgeStatus(eq(BRIDGE_NAME), any());
    }

    @Test
    void unsupportedMethod_returnsMethodNotAllowed() throws Exception {
        mockMvc.perform(put(BASE_URL + "/" + BRIDGE_NAME))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error").value("Метод не поддерживается"));

        verifyNoInteractions(bridgeService);
    }

    @Test
    void unsupportedMediaType_returnsUnsupportedMediaType() throws Exception {
        mockMvc.perform(post(BASE_URL + "/" + BRIDGE_NAME + "/discovery")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("{}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error").value("Неподдерживаемый тип содержимого"));

        verifyNoInteractions(bridgeService);
    }

    @Test
    void unexpectedException_returnsInternalServerError() throws Exception {
        given(bridgeService.getBridgeByName(BRIDGE_NAME))
                .willThrow(new IllegalStateException("boom"));

        mockMvc.perform(get(BASE_URL + "/" + BRIDGE_NAME))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("Внутренняя ошибка сервера"));

        verify(bridgeService).getBridgeByName(BRIDGE_NAME);
    }

    static Stream<Arguments> invalidDiscoveryBodies() {
        String channelArray = "[{\"name\":\"temperature\"}]";
        String sensorArray = "[" + sensorJson("sensor-1", "0x01", channelArray) + "]";
        String longName = "a".repeat(51);
        String longCode = "b".repeat(101);
        String longAddress = "c".repeat(51);

        return Stream.of(
                Arguments.of("empty buses", "{\"buses\":[]}"),
                Arguments.of("null buses", "{\"buses\":null}"),
                Arguments.of("missing buses", "{}"),
                Arguments.of("blank bus name", discoveryBody(busJson("  ", sensorArray))),
                Arguments.of("bus name too long", discoveryBody(busJson(longName, sensorArray))),
                Arguments.of("null sensors", discoveryBody(busJson("bus-1", "null"))),
                Arguments.of("missing sensors", discoveryBody("{\"name\":\"bus-1\"}")),
                Arguments.of("blank sensor code",
                        discoveryBody(busJson("bus-1", "[" + sensorJson("  ", "0x01", channelArray) + "]"))),
                Arguments.of("sensor code too long",
                        discoveryBody(busJson("bus-1", "[" + sensorJson(longCode, "0x01", channelArray) + "]"))),
                Arguments.of("blank address",
                        discoveryBody(busJson("bus-1", "[" + sensorJson("sensor-1", "  ", channelArray) + "]"))),
                Arguments.of("address too long",
                        discoveryBody(busJson("bus-1", "[" + sensorJson("sensor-1", longAddress, channelArray) + "]"))),
                Arguments.of("null channels", discoveryBody(
                        busJson("bus-1", "[" + sensorJson("sensor-1", "0x01", "null") + "]"))),
                Arguments.of("missing channels", discoveryBody(
                        busJson("bus-1", "[{\"sensorCode\":\"sensor-1\",\"address\":\"0x01\"}]"))),
                Arguments.of("blank channel name", discoveryBody(
                        busJson("bus-1", "[" + sensorJson("sensor-1", "0x01", "[{\"name\":\"  \"}]") + "]"))),
                Arguments.of("channel name too long", discoveryBody(
                        busJson("bus-1", "[" + sensorJson("sensor-1", "0x01", "[{\"name\":\"" + longName + "\"}]") + "]"))));
    }

    private static String discoveryBody(String busJson) {
        return "{\"buses\":[" + busJson + "]}";
    }

    private static String busJson(String name, String sensorsJson) {
        return "{\"name\":\"" + name + "\",\"sensors\":" + sensorsJson + "}";
    }

    private static String sensorJson(String sensorCode, String address, String channelsJson) {
        return "{\"sensorCode\":\"" + sensorCode + "\",\"address\":\"" + address
                + "\",\"channels\":" + channelsJson + "}";
    }

    private BridgeRequestDto validDiscoveryRequest() {
        ChannelRequestDto channel = new ChannelRequestDto("temperature", MetricType.TEMPERATURE, "C");
        SensorRequestDto sensor = new SensorRequestDto("sensor-1", "0x01", "model", "serial", "room",
                List.of(channel));
        BusRequestDto bus = new BusRequestDto("bus-1", List.of(sensor));
        return new BridgeRequestDto(List.of(bus));
    }

    private BridgeResponseDto bridgeResponse() {
        Instant createdAt = Instant.parse(CREATED_AT);
        Instant lastSeenAt = Instant.parse(LAST_SEEN_AT);
        ChannelResponseDto channel = new ChannelResponseDto(3L, 2L, "temperature", MetricType.TEMPERATURE, "C");
        SensorResponseDto sensor = new SensorResponseDto(2L, 1L, "sensor-1", "0x01", "model", "serial", "room",
                createdAt, List.of(channel));
        BusResponseDto bus = new BusResponseDto(1L, "bus-1", List.of(sensor));
        return new BridgeResponseDto(1L, BRIDGE_NAME, DeviceStatus.ACTIVE, createdAt, lastSeenAt, List.of(bus));
    }

    private BridgeShortResponseDto bridgeShortResponse(DeviceStatus status) {
        return new BridgeShortResponseDto(1L, BRIDGE_NAME, status,
                Instant.parse(CREATED_AT), Instant.parse(LAST_SEEN_AT));
    }

    private PageResponseDto<BridgeShortResponseDto> pageResponse(long from, int size) {
        return new PageResponseDto<>(List.of(bridgeShortResponse(DeviceStatus.ACTIVE)), from, size, 1L, 1);
    }
}
