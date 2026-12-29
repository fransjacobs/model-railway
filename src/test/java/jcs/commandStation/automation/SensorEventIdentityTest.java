/*
 * Copyright 2026 Frans Jacobs.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package jcs.commandStation.automation;

import com.dieselpoint.norm.Database;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.function.BiFunction;
import jcs.commandStation.FeedbackController;
import jcs.commandStation.JCSCommandStation;
import jcs.commandStation.events.SensorEvent;
import jcs.commandStation.marklin.cs.can.CanMessage;
import jcs.commandStation.marklin.cs.can.CanMessageFactory;
import jcs.commandStation.marklin.cs.can.parser.FeedbackEventMessage;
import jcs.commandStation.marklin.cs.can.parser.SensorStatusQuery;
import jcs.entities.SensorBean;
import jcs.persistence.H2PersistenceService;
import jcs.persistence.PersistenceFactory;
import jcs.persistence.sqlmakers.H2SqlMaker;
import org.h2.tools.RunScript;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;

class SensorEventIdentityTest {

  private static final String MARKLIN = "marklin.cs";
  private static final String ECOS = "esu-ecos";
  private static final int MARKLIN_BUS_0 = 1;
  private static final int MARKLIN_BUS_1 = 1001;
  private static final int ECOS_BUS_0 = 201;

  private final SensorMonitor monitor = new SensorMonitor();
  private final List<String> blockEvents = new ArrayList<>();
  private Connection keeper;
  private InMemoryPersistence persistence;
  private Field factoryInstance;
  private Object previousFactory;
  private JCSCommandStation station;
  private Method handleSensorEvent;

  @BeforeEach
  void setUp() throws Exception {
    String url = "jdbc:h2:mem:sensor_identity_" + UUID.randomUUID() + ";DATABASE_TO_LOWER=TRUE";
    keeper = DriverManager.getConnection(url, "sa", "");
    try (var schema = new InputStreamReader(
            SensorEventIdentityTest.class.getResourceAsStream("/empty-jcs.sql"), StandardCharsets.UTF_8)) {
      RunScript.execute(keeper, schema);
    }
    persistence = new InMemoryPersistence(url + ";SCHEMA=jcs");

    var factoryConstructor = PersistenceFactory.class.getDeclaredConstructor();
    factoryConstructor.setAccessible(true);
    PersistenceFactory factory = factoryConstructor.newInstance();
    field(PersistenceFactory.class, "persistenceService").set(factory, persistence);
    factoryInstance = field(PersistenceFactory.class, "instance");
    previousFactory = factoryInstance.get(null);
    factoryInstance.set(null, factory);

    var stationConstructor = JCSCommandStation.class.getDeclaredConstructor(boolean.class);
    stationConstructor.setAccessible(true);
    station = stationConstructor.newInstance(false);
    handleSensorEvent = JCSCommandStation.class.getDeclaredMethod("handleSensorEvent", SensorEvent.class);
    handleSensorEvent.setAccessible(true);
    // Run the same command station dispatch and monitor handling synchronously.
    station.addAllSensorEventsListener(monitor::handleSensorEvent);

    createBlock("bus-0", MARKLIN_BUS_0, MARKLIN, 0, 65);
    createBlock("bus-1", MARKLIN_BUS_1, MARKLIN, 1, 65);
    createBlock("ecos", ECOS_BUS_0, ECOS, 0, 0);
  }

  @AfterEach
  void tearDown() throws Exception {
    try {
      if (station != null) {
        station.shutdown();
      }
    } finally {
      if (factoryInstance != null) {
        factoryInstance.set(null, previousFactory);
      }
      try {
        if (persistence != null) {
          persistence.close();
        }
      } finally {
        if (keeper != null) {
          keeper.close();
        }
      }
    }
  }

  @Test
  void sameModuleAndContactChangeOnlyTheBlockOnTheReportingBusAndStation() throws Exception {
    // The source can omit the ID or report a hardware ID that is already used
    // by a different persisted sensor.
    dispatch(sensor(null, MARKLIN, 1, 65, 1, 1), true);
    assertActiveBlocks("bus-1");
    dispatch(sensor(MARKLIN_BUS_0, ECOS, 0, 0, 1, 1), true);
    assertActiveBlocks("bus-1", "ecos");
    dispatch(sensor(MARKLIN_BUS_0, MARKLIN, 0, 65, 1, 1), true);
    assertActiveBlocks("bus-0", "bus-1", "ecos");
    dispatch(sensor(null, MARKLIN, 1, 65, 1, 1), false);
    assertActiveBlocks("bus-0", "ecos");
    dispatch(sensor(MARKLIN_BUS_0, ECOS, 0, 0, 1, 1), false);
    assertActiveBlocks("bus-0");
    dispatch(sensor(MARKLIN_BUS_0, MARKLIN, 0, 65, 1, 1), false);
    assertActiveBlocks();

    assertEquals(List.of("bus-1=true", "ecos=true", "bus-0=true",
            "bus-1=false", "ecos=false", "bus-0=false"), blockEvents);
  }

  @Test
  void unresolvedAddressCannotFallBackToAnUnrelatedSensorId() throws Exception {
    dispatch(sensor(MARKLIN_BUS_0, MARKLIN, 2, 65, 1, 1), true);
    dispatch(sensor(MARKLIN_BUS_0, ECOS, 1, 0, null, null), true);
    dispatch(sensor(MARKLIN_BUS_0, MARKLIN, 0, 65, 4, 1), true);
    dispatch(sensor(MARKLIN_BUS_0, null, 0, 65, null, null), true);
    dispatch(sensor(MARKLIN_BUS_0, MARKLIN, null, 65, null, null), true);

    assertActiveBlocks();
    assertTrue(blockEvents.isEmpty());
  }

  @Test
  void rawMarklinEventAndStatusUseAbsoluteContactAndCorrectNode() throws Exception {
    // A CAN node number and absolute contact can also occur as another
    // station's module and port. Seed that address to catch accidental routing.
    SensorBean other = sensor(501, ECOS, 0, 0, 65, MARKLIN_BUS_1);
    persistence.persist(other);
    monitor.subscribe(501, event -> fail("CAN event delivered to another station"));

    dispatch(marklinReport(FeedbackEventMessage::parse, 65, true), true);
    assertActiveBlocks("bus-1");
    dispatch(marklinReport(FeedbackEventMessage::parse, 64, false), false);
    assertActiveBlocks("bus-1");
    dispatch(marklinReport(SensorStatusQuery::parse, 65, false), false);
    assertActiveBlocks();
    assertFalse(persistence.getSensor(501).isActive());
    SensorBean olderSensor = persistence.getSensor(MARKLIN_BUS_1);
    olderSensor.setNodeId(null);
    persistence.persist(olderSensor);
    dispatch(marklinReport(FeedbackEventMessage::parse, 65, true), true);
    assertActiveBlocks("bus-1");
    assertEquals(List.of("bus-1=true", "bus-1=false", "bus-1=true"), blockEvents);
  }

  @Test
  void statusQueryUsesOnlyTheOwningControllerAndRejectsAnUnrelatedReply() throws Exception {
    FeedbackController marklin = mock(FeedbackController.class);
    FeedbackController ecos = mock(FeedbackController.class);
    field(JCSCommandStation.class, "feedbackControllers").set(station, new HashMap<>(Map.of(MARKLIN, marklin, ECOS, ecos)));
    SensorBean requested = persistence.getSensor(MARKLIN_BUS_1);
    SensorBean response = marklinReport(SensorStatusQuery::parse, 65, true);
    when(marklin.getSensorStatus(requested)).thenReturn(response);

    assertTrue(station.getSensorStatus(requested).isActive());
    verify(marklin).getSensorStatus(requested);
    verifyNoInteractions(ecos);
    var queue = (BlockingQueue<?>) field(JCSCommandStation.class, "sensorEventQueue").get(station);
    SensorEvent polled = (SensorEvent) queue.poll();
    assertNotNull(polled);
    handleSensorEvent.invoke(station, polled);
    assertActiveBlocks("bus-1");

    SensorBean wrongStation = persistence.getSensor(ECOS_BUS_0);
    when(marklin.getSensorStatus(requested)).thenReturn(wrongStation);
    assertTrue(station.getSensorStatus(requested).isActive());
    assertTrue(queue.isEmpty());
    assertActiveBlocks("bus-1");
  }

  private static SensorBean marklinReport(
          BiFunction<CanMessage, Date, SensorBean> parse,
          int node, boolean active) {
    return parse.apply(CanMessageFactory.sensorEventMessage(node, MARKLIN_BUS_1,
            active ? 1 : 0, active ? 0 : 1, 100, 1396202561), new Date());
  }

  private void dispatch(SensorBean incoming, boolean active) throws Exception {
    handleSensorEvent.invoke(station, new SensorEvent(incoming, active));
  }

  private void assertActiveBlocks(String... activeBlockIds) {
    Set<String> active = Set.of(activeBlockIds);
    for (String id : List.of("bus-0", "bus-1", "ecos")) {
      SensorBean plus = persistence.getBlock(id).getPlusSensorBean();
      assertEquals(active.contains(id), plus.isActive(), "Persisted block sensor " + id);
      assertEquals(active.contains(id), monitor.isSensorActive(plus.getId()), "Monitored block sensor " + id);
    }
  }

  private void createBlock(String id, int sensorId, String stationId, int bus, int node) {
    persistence.persist(sensor(sensorId, stationId, bus, node, 1, 1));
    persistence.persist(sensor(sensorId + 1, stationId, bus, node, 1, 2));
    persistence.execute("insert into tiles (id, tile_type, orientation, direction, x, y) values (?, 'block', 'east', 'both', ?, 0)",
            id, sensorId);
    persistence.execute("insert into blocks (id, tile_id, plus_sensor_id, min_sensor_id) values (?, ?, ?, ?)",
            id, id, sensorId, sensorId + 1);
    var block = persistence.getBlock(id);
    monitor.subscribe(block.getPlusSensorId(), event -> blockEvents.add(id + "=" + event.isActive()));
  }

  private static SensorBean sensor(Integer id, String station, Integer bus, Integer node, Integer module, Integer contact) {
    SensorBean sensor = new SensorBean(id, module, contact, node, 0, 0, station, bus);
    sensor.setName("Test sensor " + id);
    return sensor;
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }

  private static class InMemoryPersistence extends H2PersistenceService {

    InMemoryPersistence(String jdbcUrl) {
      database = new Database();
      database.setJdbcUrl(jdbcUrl);
      database.setUser("sa");
      database.setPassword("");
      database.setSqlMaker(new H2SqlMaker());
    }

    @Override
    protected void connect() {
      // The test uses an isolated database.
    }

    @Override
    protected void setJCSPropertiesAsSystemProperties() {
    }

    void execute(String sql, Object... args) {
      database.sql(sql, args).execute();
    }

    void close() {
      database.close();
    }
  }
}
