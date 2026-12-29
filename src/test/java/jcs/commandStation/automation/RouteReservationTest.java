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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import jcs.commandStation.events.SensorEvent;
import jcs.entities.AccessoryBean;
import jcs.entities.AccessoryBean.AccessoryValue;
import jcs.entities.BlockBean;
import jcs.entities.BlockBean.BlockState;
import jcs.entities.LocomotiveBean;
import jcs.entities.RouteBean;
import jcs.entities.RouteElementBean;
import jcs.entities.SensorBean;
import jcs.entities.TileBean;
import jcs.persistence.PersistenceService;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.mockito.Mockito.*;

class RouteReservationTest {

  private final Dispatcher dispatcher = mock(Dispatcher.class);
  private final PersistenceService persistence = mock(PersistenceService.class);
  private final RouteManager manager = spy(new RouteManager(dispatcher));
  private final AtomicBoolean active = new AtomicBoolean(true);
  private final List<Boolean> savedRouteLocks = new ArrayList<>();
  private final LocomotiveBean locomotive = new LocomotiveBean();
  private final AccessoryBean turnout = new AccessoryBean();
  private final RouteBean route = new RouteBean("candidate", "from", "+", "to", "-");
  private final BlockBean from = block("from", BlockState.OCCUPIED, "+");
  private final BlockBean to = block("to", BlockState.FREE, null);

  @BeforeEach
  void setUp() {
    locomotive.setId(42L);
    from.setLocomotive(locomotive);
    from.setLogicalDirection(LocomotiveBean.Direction.FORWARDS.getDirection());
    from.setPlusSensorBean(sensor(0));
    from.setMinSensorBean(sensor(1));
    to.setPlusSensorBean(sensor(2));
    to.setMinSensorBean(sensor(3));
    turnout.setId("w-1");
    turnout.setAddress(1);
    TileBean tile = new TileBean();
    tile.setTileType(TileBean.TileType.SWITCH);
    tile.setAccessoryBean(turnout);
    RouteElementBean element = new RouteElementBean(route.getId(), "node", turnout.getId(), AccessoryValue.GREEN, 0);
    element.setTileBean(tile);
    route.setRouteElements(List.of(element));

    when(dispatcher.getName()).thenReturn("TEST-LOCO");
    when(dispatcher.getLocomotiveBean()).thenReturn(locomotive);
    SensorMonitor monitor = new SensorMonitor();
    for (SensorBean sensor : List.of(from.getPlusSensorBean(), from.getMinSensorBean(),
            to.getPlusSensorBean(), to.getMinSensorBean())) {
      monitor.handleSensorEvent(new SensorEvent(sensor, false));
    }
    when(dispatcher.getSensorMonitor()).thenReturn(monitor);
    when(persistence.getBlockByTileId("from")).thenReturn(from);
    when(persistence.getBlockByTileId("to")).thenReturn(to);
    when(persistence.persistRouteOnly(route)).thenAnswer(invocation -> {
      savedRouteLocks.add(route.isLocked());
      return route;
    });
    doNothing().when(manager).pause(anyInt());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void turnoutTimeoutReleasesRouteAndAllowsRetry(boolean next) {
    doReturn(false).doReturn(true).when(manager).switchAccessory(eq(turnout), eq(AccessoryValue.GREEN), any(BooleanSupplier.class));

    assertNull(prepare(next));
    assertReleased();
    verify(persistence, never()).persist(any(BlockBean.class));
    verify(dispatcher, never()).setRouteBean(any(RouteBean.class));
    verify(dispatcher, never()).setNextRouteBean(any(RouteBean.class));

    RouteManager.Reservation retry = prepare(next);
    assertNotNull(retry);
    assertEquals(BlockState.FREE, to.getBlockState(), "Acceptance must precede block assignment");
    assertTrue(retry.accept());
    assertEquals(List.of(true, false, true), savedRouteLocks);
    assertTrue(route.isLocked());
    assertEquals(BlockState.LOCKED, to.getBlockState());
    assertEquals(locomotive.getId(), to.getLocomotiveId());
    if (next) {
      verify(dispatcher).setNextRouteBean(route);
    } else {
      verify(dispatcher).setRouteBean(route);
    }
    retry.cancel();
    assertTrue(route.isLocked(), "Exiting the preparation state must preserve an accepted route");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void destinationWriteFailureRollsBackReservation(boolean next) {
    confirmTurnout();
    RouteManager.Reservation reservation = prepare(next);
    assertNotNull(reservation);

    List<BlockState> writes = new ArrayList<>();
    when(persistence.persist(to)).thenAnswer(invocation -> {
      writes.add(to.getBlockState());
      if (writes.size() == 1) {
        throw new IllegalStateException("Injected failure after writing the destination");
      }
      return to;
    });

    assertFalse(reservation.accept());
    assertEquals(List.of(BlockState.LOCKED, BlockState.FREE), writes);
    assertReleased();
    verify(dispatcher, never()).setRouteBean(any(RouteBean.class));
    verify(dispatcher, never()).setNextRouteBean(any(RouteBean.class));
  }

  @Test
  void departureWriteFailureRestoresBothBlocks() {
    confirmTurnout();
    RouteManager.Reservation reservation = prepare(false);
    assertNotNull(reservation);

    when(persistence.persist(from)).thenThrow(new IllegalStateException("Injected departure write failure"))
            .thenReturn(from);

    assertFalse(reservation.accept());
    assertReleased();
    assertEquals(BlockState.OCCUPIED, from.getBlockState());
    assertEquals(locomotive.getId(), from.getLocomotiveId());
    assertEquals("+", from.getArrivalSuffix());
    verify(persistence, times(2)).persist(from);
    verify(persistence, times(2)).persist(to);
  }

  @Test
  void routeWriteFailureAttemptsToReleaseTheLock() {
    doAnswer(invocation -> {
      savedRouteLocks.add(route.isLocked());
      if (route.isLocked()) {
        throw new IllegalStateException("Injected failure after writing the route lock");
      }
      return route;
    }).when(persistence).persistRouteOnly(route);

    assertThrows(IllegalStateException.class, () -> prepare(false));
    assertReleased();
    verify(persistence, never()).persist(any(BlockBean.class));
  }

  @Test
  void cancellationDuringTurnoutConfirmationReleasesTheRoute() {
    doAnswer(invocation -> {
      active.set(false);
      return true;
    }).when(manager).switchAccessory(eq(turnout), eq(AccessoryValue.GREEN), any(BooleanSupplier.class));

    assertNull(prepare(false));
    assertReleased();
    verify(persistence, never()).persist(any(BlockBean.class));
  }

  @Test
  void stopBeforeAcceptanceReleasesTheRoute() {
    confirmTurnout();
    RouteManager.Reservation reservation = prepare(true);
    assertNotNull(reservation);

    active.set(false);
    assertFalse(reservation.accept());
    assertReleased();
    verify(persistence, never()).persist(any(BlockBean.class));
  }

  @Test
  void stopDuringBlockWriteRollsBackBeforePublishingRoute() {
    confirmTurnout();
    RouteManager.Reservation reservation = prepare(false);
    assertNotNull(reservation);
    when(persistence.persist(to)).thenAnswer(invocation -> {
      active.set(false);
      return to;
    });

    assertFalse(reservation.accept());
    assertReleased();
    assertEquals("+", from.getArrivalSuffix());
    verify(dispatcher, never()).setRouteBean(any(RouteBean.class));
  }

  @Test
  void destinationClaimedWhileSwitchingKeepsItsOccupant() {
    confirmTurnout();
    RouteManager.Reservation reservation = prepare(false);
    assertNotNull(reservation);

    LocomotiveBean otherLocomotive = new LocomotiveBean();
    otherLocomotive.setId(99L);
    to.setLocomotive(otherLocomotive);
    to.setBlockState(BlockState.OCCUPIED);

    assertFalse(reservation.accept());
    assertEquals(List.of(true, false), savedRouteLocks);
    assertEquals(otherLocomotive.getId(), to.getLocomotiveId());
    assertEquals(BlockState.OCCUPIED, to.getBlockState());
    verify(persistence, never()).persist(any(BlockBean.class));
  }

  private RouteManager.Reservation prepare(boolean next) {
    return manager.reserveRoute(route, next, null, active::get, persistence);
  }

  private void confirmTurnout() {
    doReturn(true).when(manager).switchAccessory(eq(turnout), eq(AccessoryValue.GREEN), any(BooleanSupplier.class));
  }

  private void assertReleased() {
    assertEquals(List.of(true, false), savedRouteLocks);
    assertFalse(route.isLocked());
    assertEquals(BlockState.FREE, to.getBlockState());
    assertNull(to.getLocomotiveId());
    assertNull(to.getArrivalSuffix());
    assertNull(to.getLogicalDirection());
  }

  private static BlockBean block(String id, BlockState state, String arrivalSuffix) {
    BlockBean block = new BlockBean();
    block.setId(id);
    block.setTileId(id);
    block.setBlockState(state);
    block.setArrivalSuffix(arrivalSuffix);
    return block;
  }

  private static SensorBean sensor(int id) {
    SensorBean sensor = new SensorBean();
    sensor.setId(id);
    return sensor;
  }
}
