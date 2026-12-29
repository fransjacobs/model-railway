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
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;
import jcs.JCS;
import jcs.commandStation.JCSCommandStation;
import jcs.entities.BlockBean;
import jcs.entities.CommandStationBean;
import jcs.entities.LocomotiveBean;
import jcs.entities.TileBean;
import jcs.persistence.PersistenceFactory;
import jcs.persistence.PersistenceService;
import jcs.ui.table.model.LocomotiveDispatcherTableModel;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.mockito.Mockito.*;

@Timeout(10)
class DispatcherIdentityTest {

  private static final String SAME_NAME = "BR 81";
  private static final String STATION_ID = "test-station";
  private static final int FIRST_UID = 10;
  private static final int SECOND_UID = 11;

  // These database IDs have the same low 32 bits and differ from both station UIDs.
  private final LocomotiveBean first = locomotive(42L, FIRST_UID, SAME_NAME);
  private final LocomotiveBean second = locomotive((1L << 32) + 42, SECOND_UID, SAME_NAME);

  private final PersistenceService persistence = mock(PersistenceService.class);
  private RailController controller;
  private Field factoryField;
  private Field stationField;
  private Object previousFactory;
  private Object previousStation;

  @BeforeEach
  void setUp() throws Exception {
    // Use real dispatchers and state machines, with isolated storage and command station fixtures.
    PersistenceFactory factory = newInstance(PersistenceFactory.class);
    Field serviceField = PersistenceFactory.class.getDeclaredField("persistenceService");
    serviceField.setAccessible(true);
    serviceField.set(factory, persistence);

    CommandStationBean station = new CommandStationBean();
    station.setId(STATION_ID);
    JCSCommandStation commandStation = mock(JCSCommandStation.class);
    when(commandStation.getCommandStationBean()).thenReturn(station);
    when(persistence.getDefaultCommandStation()).thenReturn(station);
    when(persistence.getOnTrackLocomotives()).thenReturn(List.of(first, second));
    placeOnTrack(first, FIRST_UID, "bk-1", 40);
    placeOnTrack(second, SECOND_UID, "bk-2", 140);

    controller = newInstance(RailController.class);
    factoryField = PersistenceFactory.class.getDeclaredField("instance");
    stationField = JCS.class.getDeclaredField("jcsCommandStation");
    factoryField.setAccessible(true);
    stationField.setAccessible(true);
    previousFactory = factoryField.get(null);
    previousStation = stationField.get(null);
    factoryField.set(null, factory);
    stationField.set(null, commandStation);
    controller.setAutomodeOn(true);
  }

  @AfterEach
  void tearDown() throws Exception {
    try {
      if (controller != null) {
        controller.setAutomodeOn(false);
        for (Dispatcher dispatcher : controller.getDispatchers()) {
          if (dispatcher.isLocomotiveStarted()) {
            dispatcher.stopLocomotive();
          }
        }
        await(() -> controller.getRunningDispatcherCount() == 0, "Dispatcher threads did not stop");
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

  @Test
  void sameNamedLocomotivesCanStartStopResetAndRemoveIndependently() throws Exception {
    controller.prepareAllDispatchers();

    assertEquals(2, controller.getDispatchers().size());
    Dispatcher firstDispatcher = controller.getDispatcher(first);
    Dispatcher secondDispatcher = controller.getDispatcher(second);
    assertNotNull(firstDispatcher);
    assertNotNull(secondDispatcher);
    assertNotSame(firstDispatcher, secondDispatcher);
    assertEquals(first.getId(), firstDispatcher.getLocomotiveId());
    assertEquals(second.getId(), secondDispatcher.getLocomotiveId());

    assertSame(firstDispatcher, controller.getLocomotiveDispatcher(first.getId()));
    assertSame(secondDispatcher, controller.getLocomotiveDispatcher(second.getId()));
    assertSame(firstDispatcher, controller.getDispatcher(FIRST_UID));
    assertSame(secondDispatcher, controller.getDispatcher(SECOND_UID));

    controller.startDispatcher(second);
    await(() -> "Waiting".equals(secondDispatcher.getStateName()), "Second dispatcher did not start");
    assertTrue(controller.isRunning(second));
    assertFalse(controller.isRunning(first));

    controller.startDispatcher(first);
    await(() -> "Waiting".equals(firstDispatcher.getStateName()), "First dispatcher did not start");
    assertEquals(2, controller.getRunningDispatcherCount());

    controller.stopDispatcher(first);
    await(() -> !controller.isRunning(first), "First dispatcher did not stop");
    assertTrue(controller.isRunning(second));

    controller.resetDispatcher(first);
    assertEquals("Idle", firstDispatcher.getStateName());
    assertTrue(controller.isRunning(second));

    controller.removeDispatcher(first);
    assertNull(controller.getLocomotiveDispatcher(first.getId()));
    assertSame(secondDispatcher, controller.getLocomotiveDispatcher(second.getId()));
    assertTrue(controller.isRunning(second));

    controller.stopDispatcher(second);
    await(() -> !controller.isRunning(second), "Second dispatcher did not stop");
  }

  @Test
  void refreshKeepsTheSameDispatcherWhenALocomotiveIsRenamed() {
    controller.prepareAllDispatchers();
    Dispatcher firstDispatcher = controller.getDispatcher(first);
    Dispatcher secondDispatcher = controller.getDispatcher(second);
    LocomotiveBean renamed = locomotive(second.getId(), SECOND_UID, "Renamed BR 81");
    when(persistence.getOnTrackLocomotives()).thenReturn(List.of(renamed, first));

    controller.prepareAllDispatchers();

    assertEquals(2, controller.getDispatchers().size());
    assertSame(firstDispatcher, controller.getDispatcher(first));
    assertSame(secondDispatcher, controller.getDispatcher(renamed));
  }

  @Test
  void startingAnUnregisteredOnTrackLocomotiveRegistersItsDispatcher() throws Exception {
    controller.startDispatcher(second);

    Dispatcher registered = controller.getLocomotiveDispatcher(second.getId());
    assertNotNull(registered);
    assertNull(controller.getDispatcher(first));
    await(() -> "Waiting".equals(registered.getStateName()), "Newly registered dispatcher did not start");
    assertTrue(controller.isRunning(second));
  }

  @Test
  void tableFindsRowsByLocomotiveIdWhenNamesMatch() throws Exception {
    Dispatcher firstDispatcher = new Dispatcher(controller, first);
    Dispatcher secondDispatcher = new Dispatcher(controller, second);
    Dispatcher renamedDispatcher = new Dispatcher(controller, locomotive(second.getId(), SECOND_UID, "Renamed"));

    SwingUtilities.invokeAndWait(() -> {
      LocomotiveDispatcherTableModel model = new LocomotiveDispatcherTableModel();
      model.setBeans(List.of(firstDispatcher, secondDispatcher));

      assertEquals(0, model.findRowIndex(firstDispatcher));
      assertEquals(1, model.findRowIndex(secondDispatcher));
      assertEquals(1, model.findRowIndex(renamedDispatcher));
      assertEquals(-1, new LocomotiveDispatcherTableModel().findRowIndex(secondDispatcher));
    });
  }

  private void placeOnTrack(LocomotiveBean locomotive, int uid, String blockId, int x) {
    TileBean tile = new TileBean(blockId, TileBean.TileType.BLOCK, TileBean.Orientation.EAST, x, 40);
    BlockBean block = new BlockBean(tile);
    block.setId(blockId);
    block.setLocomotive(locomotive);
    block.setArrivalSuffix("-");
    block.setLogicalDirection(LocomotiveBean.Direction.FORWARDS.getDirection());
    block.setBlockState(BlockBean.BlockState.OCCUPIED);
    block.setMinWaitTime(60);
    when(persistence.isOnTrack(locomotive)).thenReturn(true);
    when(persistence.getLocomotive(locomotive.getId())).thenReturn(locomotive);
    when(persistence.getLocomotive(uid, STATION_ID)).thenReturn(locomotive);
    when(persistence.getBlockByLocomotiveId(locomotive.getId())).thenReturn(block);
    when(persistence.getBlock(blockId)).thenReturn(block);
    when(persistence.getTileBean(blockId)).thenReturn(tile);
    when(persistence.getRoutes(blockId, "+")).thenReturn(List.of());
  }

  private static LocomotiveBean locomotive(long id, int uid, String name) {
    LocomotiveBean locomotive = new LocomotiveBean();
    locomotive.setId(id);
    locomotive.setUid((long) uid);
    locomotive.setAddress(uid);
    locomotive.setName(name);
    locomotive.setVelocity(0);
    return locomotive;
  }

  private static <T> T newInstance(Class<T> type) throws ReflectiveOperationException {
    var constructor = type.getDeclaredConstructor();
    constructor.setAccessible(true);
    return constructor.newInstance();
  }

  private static void await(BooleanSupplier condition, String message) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
    while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
      Thread.sleep(10);
    }
    assertTrue(condition.getAsBoolean(), message);
  }
}
