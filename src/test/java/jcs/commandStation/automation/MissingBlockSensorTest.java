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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import jcs.JCS;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.mockito.Mockito.*;

@Timeout(10)
class MissingBlockSensorTest {

  private final PersistenceService persistence = mock(PersistenceService.class);
  private final JCSCommandStation station = mock(JCSCommandStation.class);
  private final Dispatcher dispatcher = mock(Dispatcher.class);
  private final SensorMonitor monitor = new SensorMonitor();
  private final RouteManager manager = new RouteManager(dispatcher);
  private final BlockBean from = block("from", 0, 1);
  private final BlockBean to = block("to", 2, 3);
  private final BlockBean alternate = block("alternate", 4, 5);
  private final RouteBean route = new RouteBean("candidate", "from", "+", "to", "-");
  private final RouteBean alternateRoute = new RouteBean("alternate-route", "from", "+", "alternate", "-");
  private final List<Boolean> savedRouteLocks = new ArrayList<>();
  private Field factoryField;
  private Field stationField;
  private Object previousFactory;
  private Object previousStation;

  @BeforeEach
  void setUp() throws Exception {
    // The real monitor and route lookup also call the singleton services from their worker threads.
    var constructor = PersistenceFactory.class.getDeclaredConstructor();
    constructor.setAccessible(true);
    PersistenceFactory factory = constructor.newInstance();
    Field serviceField = PersistenceFactory.class.getDeclaredField("persistenceService");
    serviceField.setAccessible(true);
    serviceField.set(factory, persistence);

    factoryField = PersistenceFactory.class.getDeclaredField("instance");
    stationField = JCS.class.getDeclaredField("jcsCommandStation");
    factoryField.setAccessible(true);
    stationField.setAccessible(true);
    previousFactory = factoryField.get(null);
    previousStation = stationField.get(null);
    factoryField.set(null, factory);
    stationField.set(null, station);

    LocomotiveBean locomotive = new LocomotiveBean();
    locomotive.setId(42L);
    locomotive.setName("Test locomotive");
    from.setLocomotive(locomotive);
    from.setBlockState(BlockState.OCCUPIED);
    from.setArrivalSuffix("-");
    from.setLogicalDirection(LocomotiveBean.Direction.FORWARDS.getDirection());
    when(dispatcher.getName()).thenReturn(locomotive.getName());
    when(dispatcher.getLocomotiveBean()).thenReturn(locomotive);
    when(dispatcher.getDepartureBlockId()).thenReturn(from.getId());
    when(dispatcher.getDestinationBlock()).thenReturn(from);
    when(dispatcher.getSensorMonitor()).thenReturn(monitor);
    for (BlockBean block : List.of(from, to, alternate)) {
      monitor.handleSensorEvent(new SensorEvent(block.getPlusSensorBean(), false));
      monitor.handleSensorEvent(new SensorEvent(block.getMinSensorBean(), false));
    }
    when(persistence.getBlock(from.getId())).thenReturn(from);
    when(persistence.getBlockByTileId(from.getTileId())).thenReturn(from);
    when(persistence.getBlockByTileId(to.getTileId())).thenReturn(to);
    when(persistence.getBlockByTileId(alternate.getTileId())).thenReturn(alternate);
    when(persistence.getRoutes("from", "+")).thenReturn(List.of(route));
    when(persistence.persistRouteOnly(route)).thenAnswer(invocation -> {
      savedRouteLocks.add(route.isLocked());
      return route;
    });
  }

  @AfterEach
  void tearDown() throws Exception {
    try {
      if (monitor.isAlive()) {
        monitor.stopMonitor();
        monitor.join(2_000);
        assertFalse(monitor.isAlive());
      }
    } finally {
      if (stationField != null) {
        stationField.set(null, previousStation);
      }
      if (factoryField != null) {
        factoryField.set(null, previousFactory);
      }
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void incompleteDestinationIsExcludedAndACompleteAlternativeStillWorks(boolean missingPlus) {
    if (missingPlus) {
      to.setPlusSensorBean(null);
    } else {
      to.setMinSensorBean(null);
    }

    assertFalse(manager.searchRoute());
    assertNull(manager.findNextRoute());
    assertNull(manager.reserveRoute(route, false, null, () -> true, persistence));
    assertNull(manager.reserveRoute(route, true, null, () -> true, persistence));
    verify(persistence, never()).persistRouteOnly(any(RouteBean.class));

    when(persistence.getRoutes("from", "+")).thenReturn(List.of(route, alternateRoute));
    assertTrue(manager.searchRoute());
    assertSame(alternateRoute, manager.findNextRoute());
  }

  @Test
  void incompleteDepartureCannotBeUsedForFirstOrNextRoute() {
    from.setMinSensorBean(null);
    assertFalse(manager.searchRoute());
    assertNull(manager.findNextRoute());
    assertNull(manager.reserveRoute(route, false, null, () -> true, persistence));
    verify(persistence, never()).getRoutes(anyString(), anyString());
    verify(persistence, never()).persistRouteOnly(any(RouteBean.class));
  }

  @Test
  void rejectsUnresolvedAndDuplicateSensorLinks() {
    to.setMinSensorBean(null);
    to.setMinSensorId(99); // Persisted ID with no resolved sensor.
    assertFalse(manager.searchRoute());
    assertNull(manager.findNextRoute());

    to.setMinSensorBean(to.getPlusSensorBean());
    assertFalse(manager.searchRoute());
    assertNull(manager.findNextRoute());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void unlinkingASensorDuringPreparationReleasesTheRoute(boolean next) {
    RouteManager.Reservation reservation = manager.reserveRoute(route, next, null, () -> true, persistence);
    assertNotNull(reservation);

    (next ? from : to).setMinSensorBean(null);

    assertFalse(reservation.accept());
    assertEquals(List.of(true, false), savedRouteLocks);
    assertFalse(route.isLocked());
    assertEquals(BlockState.FREE, to.getBlockState());
    assertNull(to.getLocomotiveId());
    verify(persistence, never()).persist(any(BlockBean.class));
  }

  @Test
  void incompleteBlockDoesNotKillTheSensorEventThread() throws Exception {
    // Put the incomplete block first, so the monitor encounters it while scanning for a match.
    to.setMinSensorBean(null);
    when(persistence.getBlocks()).thenReturn(List.of(to, from));
    when(persistence.getAssignedSensors()).thenReturn(List.of(from.getPlusSensorBean(), from.getMinSensorBean()));
    CountDownLatch registered = new CountDownLatch(1);
    doAnswer(invocation -> {
      registered.countDown();
      return null;
    }).when(station).addAllSensorEventsListener(monitor);

    monitor.start();
    assertTrue(registered.await(2, TimeUnit.SECONDS));
    CountDownLatch laterEventProcessed = new CountDownLatch(1);
    monitor.subscribe(from.getMinSensorId(), event -> laterEventProcessed.countDown());

    monitor.onSensorChange(new SensorEvent(from.getPlusSensorBean(), true));
    monitor.onSensorChange(new SensorEvent(from.getMinSensorBean(), true));

    assertTrue(laterEventProcessed.await(2, TimeUnit.SECONDS), "Monitor did not process the event following the incomplete block");
    assertTrue(monitor.isAlive());
    assertTrue(monitor.isSensorActive(from.getPlusSensorId()));
    assertEquals(BlockState.FREE, to.getBlockState());
    verify(station, never()).switchPower(false);
  }

  private static BlockBean block(String id, int plusId, int minId) {
    TileBean tile = new TileBean(id, TileBean.TileType.BLOCK, TileBean.Orientation.EAST, plusId * 40 + 40, 40);
    BlockBean block = new BlockBean(tile);
    block.setBlockState(BlockState.FREE);
    block.setPlusSensorBean(sensor(plusId));
    block.setMinSensorBean(sensor(minId));
    return block;
  }

  private static SensorBean sensor(int id) {
    SensorBean sensor = new SensorBean();
    sensor.setId(id);
    return sensor;
  }
}
