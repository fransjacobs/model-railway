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

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import jcs.JCS;
import jcs.commandStation.FeedbackController;
import jcs.commandStation.JCSCommandStation;
import jcs.commandStation.events.SensorEvent;
import jcs.entities.BlockBean;
import jcs.entities.BlockBean.BlockState;
import jcs.entities.LocomotiveBean;
import jcs.entities.RouteBean;
import jcs.entities.SensorBean;
import jcs.entities.TileBean;
import jcs.persistence.PersistenceFactory;
import jcs.persistence.PersistenceService;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.mockito.Mockito.*;

@Timeout(10)
class FeedbackReadinessTest {

  private final PersistenceService persistence = mock(PersistenceService.class);
  private final JCSCommandStation station = mock(JCSCommandStation.class);
  private final Dispatcher dispatcher = mock(Dispatcher.class);
  private final RouteManager routes = new RouteManager(dispatcher);
  private final SensorMonitor monitor = new SensorMonitor();
  private final BlockBean from = block("from", 0);
  private final BlockBean to = block("to", 2);
  private final RouteBean route = new RouteBean("test-route", "from", "+", "to", "-");
  private final LocomotiveBean locomotive = new LocomotiveBean();
  private RailController rail;
  private Field factoryField;
  private Field stationField;
  private Object previousFactory;
  private Object previousStation;

  @BeforeEach
  void setUp() throws Exception {
    var constructor = PersistenceFactory.class.getDeclaredConstructor();
    constructor.setAccessible(true);
    PersistenceFactory factory = constructor.newInstance();
    field(PersistenceFactory.class, "persistenceService").set(factory, persistence);
    factoryField = field(PersistenceFactory.class, "instance");
    stationField = field(JCS.class, "jcsCommandStation");
    previousFactory = factoryField.get(null);
    previousStation = stationField.get(null);
    factoryField.set(null, factory);
    stationField.set(null, station);

    var railConstructor = RailController.class.getDeclaredConstructor();
    railConstructor.setAccessible(true);
    rail = railConstructor.newInstance();

    when(station.isConnected()).thenReturn(true);
    when(station.isPowerOn()).thenReturn(true);
    when(station.refreshSensorStatus(any(SensorBean.class), any(BooleanSupplier.class))).thenReturn(null);
    when(persistence.getBlocks()).thenReturn(List.of(from, to));
    when(persistence.getBlockByTileId("from")).thenReturn(from);
    when(persistence.getBlockByTileId("to")).thenReturn(to);
    locomotive.setId(42L);
    locomotive.setName("Test locomotive");
    locomotive.setDirection(LocomotiveBean.Direction.FORWARDS);
    from.setLocomotive(locomotive);
    from.setBlockState(BlockState.OCCUPIED);
    from.setLogicalDirection(LocomotiveBean.Direction.FORWARDS.getDirection());
    when(persistence.getLocomotive(42L)).thenReturn(locomotive);

    when(dispatcher.getSensorMonitor()).thenReturn(monitor);
    when(dispatcher.getRouteManager()).thenReturn(routes);
    when(dispatcher.getLocomotiveId()).thenReturn(42L);
    when(dispatcher.getLocomotiveBean()).thenReturn(locomotive);
    when(dispatcher.getDepartureBlock()).thenReturn(from);
    when(dispatcher.getDestinationBlock()).thenReturn(to);
    when(dispatcher.getRouteBean()).thenReturn(route);
    for (SensorBean sensor : sensors()) {
      monitor.subscribeWithoutCallback(sensor.getId());
    }
  }

  @AfterEach
  void tearDown() throws Exception {
    try {
      for (SensorMonitor candidate : new SensorMonitor[] {monitor, rail == null ? null : rail.getSensorMonitor()}) {
        if (candidate != null) {
          candidate.stopMonitor();
          candidate.join(2_000);
          assertFalse(candidate.isAlive());
        }
      }
    } finally {
      if (factoryField != null) {
        factoryField.set(null, previousFactory);
        stationField.set(null, previousStation);
      }
    }
  }

  @Test
  void automodeWaitsForStartupRefreshWithoutBlockingTheCommandThread() throws Exception {
    CountDownLatch polling = new CountDownLatch(1);
    CountDownLatch reply = new CountDownLatch(1);
    when(station.refreshSensorStatus(any(SensorBean.class), any(BooleanSupplier.class))).thenAnswer(call -> {
      polling.countDown();
      assertTrue(reply.await(5, TimeUnit.SECONDS));
      return null;
    });

    try {
      assertTrue(rail.startAutoMode());
      assertTrue(polling.await(2, TimeUnit.SECONDS));
      rail.checkFeedbackReadiness();
      assertFalse(rail.isAutoModeActive());
      assertEquals(RailController.PENDING, rail.getStatus());
    } finally {
      reply.countDown();
    }

    SensorMonitor activeMonitor = rail.getSensorMonitor();
    await(activeMonitor::isInitialRefreshComplete);
    rail.checkFeedbackReadiness();
    assertFalse(rail.isAutoModeActive(), "A finished sweep without any readings is not ready");

    activeMonitor.onSensorChange(new SensorEvent(from.getPlusSensorBean(), false));
    activeMonitor.onSensorChange(new SensorEvent(from.getMinSensorBean(), false));
    await(activeMonitor::isReadyForAutomode);
    rail.checkFeedbackReadiness();
    assertTrue(rail.isAutoModeActive());
    assertEquals(RailController.STARTED, rail.getStatus());
  }

  @Test
  void unknownAndOccupiedFeedbackPreventReservationAndDeparture() {
    // All beans have an inactive DB value. None is a fresh report yet.
    monitor.registerAllSensors();
    report(from.getPlusSensorBean(), false);
    report(from.getMinSensorBean(), true);
    report(to.getPlusSensorBean(), false);
    assertNull(routes.reserveRoute(route, false, null, () -> true, persistence));
    verify(persistence, never()).persistRouteOnly(any(RouteBean.class));

    DepartingState departing = new DepartingState();
    departing.onEnter(dispatcher);
    assertSame(departing, departing.execute());
    verify(dispatcher, never()).changeLocomotiveVelocity(anyDouble());

    report(to.getMinSensorBean(), true);
    assertNull(routes.reserveRoute(route, false, null, () -> true, persistence));

    report(to.getMinSensorBean(), false);
    RouteManager.Reservation reservation = routes.reserveRoute(route, false, null, () -> true, persistence);
    assertNotNull(reservation);

    monitor.suspendForConnectionLoss();
    assertFalse(reservation.accept());
    assertFalse(route.isLocked());
    assertEquals(BlockState.FREE, to.getBlockState());

    monitor.resumeAfterConnectionRestored();
    for (SensorBean sensor : sensors()) {
      report(sensor, false);
    }
    assertInstanceOf(RunningState.class, departing.execute());
    verify(dispatcher).changeLocomotiveVelocity(doubleThat(speed -> speed > 0));
  }

  @Test
  @SuppressWarnings("unchecked")
  void reconnectWaitsForFreshRouteFeedbackInsteadOfUsingPreviousLevels() throws Exception {
    rail.setSensorMonitor(monitor);
    ((Map<Long, Dispatcher>) field(RailController.class, "dispatchers").get(rail)).put(42L, dispatcher);
    for (SensorBean sensor : sensors()) {
      report(sensor, false);
    }
    rail.suspendForConnectionLoss();
    verify(dispatcher).suspendForConnectionLoss();
    assertFalse(monitor.isFeedbackKnown(to.getPlusSensorId(), to.getMinSensorId()));

    rail.connectionRestored();
    monitor.registerAllSensors();
    rail.checkFeedbackReadiness();
    verify(dispatcher, never()).resumeAfterConnectionRestored();
    assertFalse(rail.startAutoMode());

    for (SensorBean sensor : sensors()) {
      report(sensor, false);
    }
    rail.checkFeedbackReadiness();
    verify(dispatcher).resumeAfterConnectionRestored();
    assertFalse(rail.isAutoModeActive());
  }

  @Test
  void aPollFromThePreviousConnectionCannotPopulateTheNewSession() throws Exception {
    CountDownLatch polling = new CountDownLatch(1);
    CountDownLatch reply = new CountDownLatch(1);
    when(station.refreshSensorStatus(eq(from.getPlusSensorBean()), any(BooleanSupplier.class)))
            .thenAnswer(call -> {
              polling.countDown();
              assertTrue(reply.await(5, TimeUnit.SECONDS));
              return false;
            }).thenReturn(null);
    monitor.start();
    try {
      assertTrue(polling.await(2, TimeUnit.SECONDS));
      monitor.suspendForConnectionLoss();
      monitor.resumeAfterConnectionRestored();
    } finally {
      reply.countDown();
    }

    await(monitor::isInitialRefreshComplete);
    report(from.getMinSensorBean(), false);
    assertFalse(monitor.isFeedbackClear(from.getPlusSensorId(), from.getMinSensorId()));
    report(from.getPlusSensorBean(), false);
    assertTrue(monitor.isFeedbackClear(from.getPlusSensorId(), from.getMinSensorId()));
  }

  @Test
  void aPhysicalControllerEchoingTheStoredBeanDoesNotConfirmFeedback() throws Exception {
    var constructor = JCSCommandStation.class.getDeclaredConstructor(boolean.class);
    constructor.setAccessible(true);
    JCSCommandStation commandStation = constructor.newInstance(false);
    try {
      FeedbackController controller = mock(FeedbackController.class);
      SensorBean requested = from.getPlusSensorBean();
      requested.setCommandStationId("feedback");
      when(controller.getSensorStatus(requested)).thenReturn(requested);
      when(persistence.getSensor(requested.getId())).thenReturn(requested);
      field(JCSCommandStation.class, "feedbackControllers").set(commandStation,
              new HashMap<>(Map.of("feedback", controller)));

      assertNull(commandStation.refreshSensorStatus(requested, () -> true));
      when(controller.isVirtual()).thenReturn(true);
      assertEquals(Boolean.FALSE, commandStation.refreshSensorStatus(requested, () -> true));
    } finally {
      commandStation.shutdown();
    }
  }

  private void report(SensorBean sensor, boolean active) {
    monitor.handleSensorEvent(new SensorEvent(sensor, active));
  }

  private List<SensorBean> sensors() {
    return List.of(from.getPlusSensorBean(), from.getMinSensorBean(), to.getPlusSensorBean(), to.getMinSensorBean());
  }

  private static void await(BooleanSupplier done) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
    while (!done.getAsBoolean() && System.nanoTime() < deadline) {
      Thread.sleep(10);
    }
    assertTrue(done.getAsBoolean());
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }

  private static BlockBean block(String id, int firstSensor) {
    var tile = new TileBean(id, TileBean.TileType.BLOCK, TileBean.Orientation.EAST, firstSensor * 40, 0);
    var block = new BlockBean(tile);
    block.setBlockState(BlockState.FREE);
    block.setPlusSensorBean(sensor(firstSensor));
    block.setMinSensorBean(sensor(firstSensor + 1));
    return block;
  }

  private static SensorBean sensor(int id) {
    SensorBean bean = new SensorBean();
    bean.setId(id);
    bean.setStatus(0);
    return bean;
  }
}
