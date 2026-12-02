package com.github.zavyalovra.pisense.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.zavyalovra.pisense.common.dto.BridgeRequestDto;
import com.github.zavyalovra.pisense.common.dto.BusRequestDto;
import com.github.zavyalovra.pisense.common.dto.ChannelRequestDto;
import com.github.zavyalovra.pisense.common.dto.SensorRequestDto;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BridgeController.class)
@Import(ErrorHandler.class)
class BridgeControllerTest {

    private static final String BASE_URL = "/api/v1/bridges";
    private static final String BRIDGE_NAME = "bridge-1";
    private static final Instant CREATED_AT = Instant.parse("2024-01-01T00:00:00Z");
    private static final Instant LAST_SEEN_AT = Instant.parse("2024-01-02T00:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private BridgeService bridgeService;

    @Test
    void discovery_returnsBridgeResponse() throws Exception {
        BridgeResponseDto response = bridgeResponse();
        when(bridgeService.discover(eq(BRIDGE_NAME), any(BridgeRequestDto.class))).thenReturn(response);

        mockMvc.perform(post(BASE_URL + "/" + BRIDGE_NAME + "/discovery")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validBridgeRequest())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value(BRIDGE_NAME))
                .andExpect(jsonPath("$.status").value(DeviceStatus.ACTIVE.name()))
                .andExpect(jsonPath("$.buses").isArray());

        ArgumentCaptor<BridgeRequestDto> captor = ArgumentCaptor.forClass(BridgeRequestDto.class);
        verify(bridgeService).discover(eq(BRIDGE_NAME), captor.capture());
        assertEquals("bus-1", captor.getValue().getBuses().get(0).getName());
        assertEquals("sensor-1", captor.getValue().getBuses().get(0).getSensors().get(0).getSensorCode());
    }

    @ParameterizedTest
    @MethodSource("invalidDiscoveryBodies")
    void discovery_withInvalidBody_returnsBadRequest(String body) throws Exception {
        mockMvc.perform(post(BASE_URL + "/" + BRIDGE_NAME + "/discovery")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"))
                .andExpect(jsonPath("$.description").isNotEmpty());

        verifyNoInteractions(bridgeService);
    }

    @Test
    void discovery_withUnreadableBody_returnsBadRequest() throws Exception {
        mockMvc.perform(post(BASE_URL + "/" + BRIDGE_NAME + "/discovery")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"))
                .andExpect(jsonPath("$.description").value("Тело запроса не удалось разобрать"));

        verifyNoInteractions(bridgeService);
    }

    @Test
    void findBridges_withDefaultPagination_returnsPage() throws Exception {
        PageResponseDto<BridgeShortResponseDto> page = new PageResponseDto<>(
                List.of(bridgeShortResponse()), 0, 20, 1, 1);
        when(bridgeService.getAllBridge(0, 20)).thenReturn(page);

        mockMvc.perform(get(BASE_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.content[0].name").value(BRIDGE_NAME))
                .andExpect(jsonPath("$.from").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));

        verify(bridgeService).getAllBridge(0, 20);
    }

    @Test
    void findBridges_withExplicitPagination_passesParametersToService() throws Exception {
        PageResponseDto<BridgeShortResponseDto> page = new PageResponseDto<>(
                List.of(), 40, 10, 0, 0);
        when(bridgeService.getAllBridge(40, 10)).thenReturn(page);

        mockMvc.perform(get(BASE_URL)
                        .param("from", "40")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value(40))
                .andExpect(jsonPath("$.size").value(10));

        verify(bridgeService).getAllBridge(40, 10);
    }

    @Test
    void findBridges_withInvalidPaginationType_returnsBadRequest() throws Exception {
        mockMvc.perform(get(BASE_URL).param("from", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"))
                .andExpect(jsonPath("$.description").value("Параметр 'from' имеет неверный формат"));

        verifyNoInteractions(bridgeService);
    }

    @Test
    void findBridgesByName_returnsBridgeResponse() throws Exception {
        when(bridgeService.getBridgeByName(BRIDGE_NAME)).thenReturn(bridgeResponse());

        mockMvc.perform(get(BASE_URL + "/" + BRIDGE_NAME))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value(BRIDGE_NAME))
                .andExpect(jsonPath("$.status").value(DeviceStatus.ACTIVE.name()));

        verify(bridgeService).getBridgeByName(BRIDGE_NAME);
    }

    @Test
    void findBridgesByName_whenNotFound_returnsNotFound() throws Exception {
        when(bridgeService.getBridgeByName(BRIDGE_NAME))
                .thenThrow(new NotFoundException("Мост не найден"));

        mockMvc.perform(get(BASE_URL + "/" + BRIDGE_NAME))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Ресурс не найден"))
                .andExpect(jsonPath("$.description").value("Мост не найден"));

        verify(bridgeService).getBridgeByName(BRIDGE_NAME);
    }

    @Test
    void findBridgesByName_whenUnexpectedError_returnsInternalServerError() throws Exception {
        when(bridgeService.getBridgeByName(BRIDGE_NAME))
                .thenThrow(new RuntimeException("Unexpected failure"));

        mockMvc.perform(get(BASE_URL + "/" + BRIDGE_NAME))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("Внутренняя ошибка сервера"));
    }

    @Test
    void changeBridgeStatus_returnsShortBridgeResponse() throws Exception {
        BridgeStatusRequestDto request = new BridgeStatusRequestDto(DeviceStatus.DISABLED);
        BridgeShortResponseDto response = bridgeShortResponse();
        response.setStatus(DeviceStatus.DISABLED);
        when(bridgeService.changeBridgeStatus(eq(BRIDGE_NAME), any(BridgeStatusRequestDto.class)))
                .thenReturn(response);

        mockMvc.perform(patch(BASE_URL + "/" + BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value(BRIDGE_NAME))
                .andExpect(jsonPath("$.status").value(DeviceStatus.DISABLED.name()));

        ArgumentCaptor<BridgeStatusRequestDto> captor =
                ArgumentCaptor.forClass(BridgeStatusRequestDto.class);
        verify(bridgeService).changeBridgeStatus(eq(BRIDGE_NAME), captor.capture());
        assertEquals(DeviceStatus.DISABLED, captor.getValue().getStatus());
    }

    @ParameterizedTest
    @MethodSource("invalidStatusBodies")
    void changeBridgeStatus_withInvalidBody_returnsBadRequest(String body) throws Exception {
        mockMvc.perform(patch(BASE_URL + "/" + BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"))
                .andExpect(jsonPath("$.description").isNotEmpty());

        verifyNoInteractions(bridgeService);
    }

    @Test
    void changeBridgeStatus_withUnreadableBody_returnsBadRequest() throws Exception {
        mockMvc.perform(patch(BASE_URL + "/" + BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ошибка валидации"))
                .andExpect(jsonPath("$.description").value("Тело запроса не удалось разобрать"));

        verifyNoInteractions(bridgeService);
    }

    @Test
    void changeBridgeStatus_whenNotFound_returnsNotFound() throws Exception {
        when(bridgeService.changeBridgeStatus(eq(BRIDGE_NAME), any(BridgeStatusRequestDto.class)))
                .thenThrow(new NotFoundException("Мост не найден"));

        mockMvc.perform(patch(BASE_URL + "/" + BRIDGE_NAME)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new BridgeStatusRequestDto(DeviceStatus.ACTIVE))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Ресурс не найден"))
                .andExpect(jsonPath("$.description").value("Мост не найден"));
    }

    @Test
    void unsupportedHttpMethod_returnsMethodNotAllowed() throws Exception {
        mockMvc.perform(delete(BASE_URL + "/" + BRIDGE_NAME))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error").value("Метод не поддерживается"));

        verifyNoInteractions(bridgeService);
    }

    @Test
    void unsupportedContentType_returnsUnsupportedMediaType() throws Exception {
        mockMvc.perform(post(BASE_URL + "/" + BRIDGE_NAME + "/discovery")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("{}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error").value("Неподдерживаемый тип содержимого"));

        verifyNoInteractions(bridgeService);
    }

    private BridgeRequestDto validBridgeRequest() {
        ChannelRequestDto channel = new ChannelRequestDto("temperature", MetricType.TEMPERATURE, "C");
        SensorRequestDto sensor = new SensorRequestDto(
                "sensor-1", "0x1", "BME280", "SN-1", "living-room", List.of(channel));
        BusRequestDto bus = new BusRequestDto("bus-1", List.of(sensor));

        return new BridgeRequestDto(List.of(bus));
    }

    private BridgeResponseDto bridgeResponse() {
        return new BridgeResponseDto(
                1L, BRIDGE_NAME, DeviceStatus.ACTIVE, CREATED_AT, LAST_SEEN_AT, List.of());
    }

    private BridgeShortResponseDto bridgeShortResponse() {
        return new BridgeShortResponseDto(1L, BRIDGE_NAME, DeviceStatus.ACTIVE, CREATED_AT, LAST_SEEN_AT);
    }

    private static Stream<String> invalidDiscoveryBodies() {
        String tooLongName = "a".repeat(51);
        String tooLongSensorCode = "a".repeat(101);
        String tooLongAddress = "a".repeat(51);

        return Stream.of(
                "{}",
                "{\"buses\":null}",
                "{\"buses\":[]}",
                "{\"buses\":[{}]}",
                "{\"buses\":[{\"name\":\"\",\"sensors\":[]}]}",
                "{\"buses\":[{\"name\":\"" + tooLongName + "\",\"sensors\":[]}]}",
                "{\"buses\":[{\"name\":\"bus-1\",\"sensors\":null}]}",
                "{\"buses\":[{\"name\":\"bus-1\",\"sensors\":[{}]}]}",
                "{\"buses\":[{\"name\":\"bus-1\",\"sensors\":[{\"sensorCode\":\"\","
                        + "\"address\":\"0x1\",\"channels\":[]}]}]}",
                "{\"buses\":[{\"name\":\"bus-1\",\"sensors\":[{\"sensorCode\":\"" + tooLongSensorCode
                        + "\",\"address\":\"0x1\",\"channels\":[]}]}]}",
                "{\"buses\":[{\"name\":\"bus-1\",\"sensors\":[{\"sensorCode\":\"sensor-1\","
                        + "\"address\":\"\",\"channels\":[]}]}]}",
                "{\"buses\":[{\"name\":\"bus-1\",\"sensors\":[{\"sensorCode\":\"sensor-1\",\"address\":\""
                        + tooLongAddress + "\",\"channels\":[]}]}]}",
                "{\"buses\":[{\"name\":\"bus-1\",\"sensors\":[{\"sensorCode\":\"sensor-1\","
                        + "\"address\":\"0x1\",\"channels\":null}]}]}",
                "{\"buses\":[{\"name\":\"bus-1\",\"sensors\":[{\"sensorCode\":\"sensor-1\","
                        + "\"address\":\"0x1\",\"channels\":[{}]}]}]}",
                "{\"buses\":[{\"name\":\"bus-1\",\"sensors\":[{\"sensorCode\":\"sensor-1\","
                        + "\"address\":\"0x1\",\"channels\":[{\"name\":\"\"}]}]}]}",
                "{\"buses\":[{\"name\":\"bus-1\",\"sensors\":[{\"sensorCode\":\"sensor-1\","
                        + "\"address\":\"0x1\",\"channels\":[{\"name\":\"" + tooLongName + "\"}]}]}]}"
        );
    }

    private static Stream<String> invalidStatusBodies() {
        return Stream.of("{}", "{\"status\":null}", "{\"status\":\"UNKNOWN\"}");
    }
}
