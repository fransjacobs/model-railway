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

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import jcs.JCS;
import static jcs.commandStation.automation.RailController.TAG;
import jcs.commandStation.events.AllSensorEventsListener;
import jcs.commandStation.events.SensorEvent;
import jcs.entities.BlockBean;
import jcs.entities.SensorBean;
import jcs.persistence.PersistenceFactory;
import jcs.ui.layout.tiles.Tile;
import jcs.ui.layout.tiles.TileCache;
import org.tinylog.Logger;

/**
 * The Sensor monitor monitors the state of all sensors during automatic driving.
 */
public class SensorMonitor extends Thread implements AllSensorEventsListener {

  private final Map<Integer, List<SensorEventCallback>> subscribers;
  private final Set<Integer> subscribersWithoutCallback;

  private final Map<Integer, SensorBean> sensorBeans;
  private static final long FEEDBACK_RETRY_NANOS = TimeUnit.SECONDS.toNanos(2);

  private static final class FeedbackSession {

    private final Map<Integer, Boolean> levels = new ConcurrentHashMap<>();
    private final BlockingQueue<SensorEvent> events = new LinkedBlockingQueue<>();
    private List<BlockBean> blocks = List.of();
    private volatile boolean initialRefreshComplete;
    private long nextRetry;
  }

  private volatile FeedbackSession feedback = new FeedbackSession();
  private volatile boolean running;
  private volatile boolean stopRequested;

  public SensorMonitor() {
    this(null);
  }

  public SensorMonitor(ThreadGroup threadGroup) {
    super(threadGroup, "RC-SENSOR-MONITOR");

    subscribers = new ConcurrentHashMap<>();
    subscribersWithoutCallback = ConcurrentHashMap.newKeySet();
    sensorBeans = new ConcurrentHashMap<>();
  }

  Map<Integer, SensorBean> getSensorBeans() {
    return sensorBeans;
  }

  /**
   * Subscribe to events from a specific sensor(Id)
   *
   * @param sensorId
   * @param callback
   */
  public void subscribe(Integer sensorId, SensorEventCallback callback) {
    if (sensorId == null) {
      return;
    }
    subscribers.computeIfAbsent(sensorId, k -> new CopyOnWriteArrayList<>()).add(callback);

    if (Logger.isTraceEnabled() && callback instanceof Dispatcher d) {
      String sensorType;
      if (sensorId.equals(d.getEnterSensorId())) {
        sensorType = "enter";
      } else if (sensorId.equals(d.getInSensorId())) {
        sensorType = "in";
      } else {
        sensorType = "other";
      }
      Logger.tag(TAG).trace("Subscribed " + sensorType + " sensorId: " + sensorId + " for " + d.getName());
    }
  }

  public void subscribeWithoutCallback(Integer sensorId) {
    if (sensorId != null) {
      subscribersWithoutCallback.add(sensorId);
    }
  }

  Map<Integer, List<SensorEventCallback>> getSubscribers() {
    return subscribers;
  }

  @SuppressWarnings("unused")
  Set<Integer> getSubscribersWithoutCallback() {
    return subscribersWithoutCallback;
  }

  public boolean isSensorActive(Integer sensorId) {
    FeedbackSession session = feedback;
    return session != null && sensorId != null && Boolean.TRUE.equals(session.levels.get(sensorId));
  }

  boolean isFeedbackKnown(Integer plusId, Integer minId) {
    FeedbackSession session = feedback;
    return session != null && plusId != null && minId != null
            && session.levels.containsKey(plusId) && session.levels.containsKey(minId)
            && feedback == session;
  }

  boolean isFeedbackClear(Integer plusId, Integer minId) {
    FeedbackSession session = feedback;
    return session != null && plusId != null && minId != null
            && Boolean.FALSE.equals(session.levels.get(plusId))
            && Boolean.FALSE.equals(session.levels.get(minId)) && feedback == session;
  }

  boolean isInitialRefreshComplete() {
    FeedbackSession session = feedback;
    return session != null && session.initialRefreshComplete && feedback == session;
  }

  boolean isReadyForAutomode() {
    FeedbackSession session = feedback;
    if (session == null || !session.initialRefreshComplete) {
      return false;
    }
    for (BlockBean block : session.blocks) {
      Integer plus = block.getPlusSensorId();
      Integer min = block.getMinSensorId();
      if (plus != null && min != null && !plus.equals(min)
              && block.getPlusSensorBean() != null && block.getMinSensorBean() != null
              && session.levels.containsKey(plus) && session.levels.containsKey(min)) {
        return feedback == session;
      }
    }
    return false;
  }

  /**
   * Unsubscribe from sensor events
   *
   * @param sensorId
   * @param callback
   */
  public void unsubscribe(Integer sensorId, SensorEventCallback callback) {
    if (sensorId == null) {
      return;
    }
    List<SensorEventCallback> callbacks = subscribers.get(sensorId);
    if (callbacks != null) {
      callbacks.remove(callback);
      if (callbacks.isEmpty()) {
        subscribers.remove(sensorId);
      }

      if (Logger.isTraceEnabled() && callback instanceof Dispatcher d) {
        String sensorType;
        if (sensorId.equals(d.getEnterSensorId())) {
          sensorType = "enter";
        } else if (sensorId.equals(d.getInSensorId())) {
          sensorType = "in";
        } else {
          sensorType = "other";
        }
        Logger.tag(TAG).trace("Unsubscribed " + sensorType + " sensorId: " + sensorId + " for " + d.getName());
      }

    } else {
      //remove all
      subscribers.remove(sensorId);
    }

    subscribersWithoutCallback.remove(sensorId);
  }

  public boolean isSensorRegisteredWithCallback(Integer sensorId) {
    List<SensorEventCallback> callbacks = sensorId == null ? null : subscribers.get(sensorId);
    return callbacks != null && !callbacks.isEmpty();
  }

  public boolean isSensorRegisteredWithoutCallback(Integer sensorId) {
    return sensorId != null && subscribersWithoutCallback.contains(sensorId);
  }

  synchronized void suspendForConnectionLoss() {
    feedback = null;
    // Keep subscribers for preserved routes. The next session starts with no readings.
  }

  synchronized void resumeAfterConnectionRestored() {
    if (!stopRequested && feedback == null) {
      feedback = new FeedbackSession();
    }
  }

  synchronized void stopMonitor() {
    Logger.tag(TAG).trace("Stopping Monitor...");
    stopRequested = true;
    running = false;
    feedback = null;
    interrupt();
  }

  boolean isRunning() {
    return running;
  }

  void registerAllSensors() {
    FeedbackSession session = feedback;
    if (session != null) {
      registerAllSensors(session);
    }
  }

  private void registerAllSensors(FeedbackSession session) {
    var persistence = PersistenceFactory.getService();
    sensorBeans.clear();
    for (SensorBean sensor : persistence.getAssignedSensors()) {
      registerSensor(sensor);
    }
    session.blocks = persistence.getBlocks();
    for (BlockBean block : session.blocks) {
      registerSensor(block.getPlusSensorBean());
      registerSensor(block.getMinSensorBean());
    }
    refreshUnknownSensors(session);
    if (feedback == session) {
      session.initialRefreshComplete = true;
      Logger.tag(TAG).debug("Initial feedback refresh finished: {} of {} sensors reported",
              sensorBeans.keySet().stream().filter(session.levels::containsKey).count(), sensorBeans.size());
    }
  }

  private void registerSensor(SensorBean sensor) {
    if (sensor != null && sensor.getId() != null) {
      sensorBeans.putIfAbsent(sensor.getId(), sensor);
    }
  }

  private void refreshUnknownSensors(FeedbackSession session) {
    var station = JCS.getJcsCommandStation();
    for (SensorBean sensor : sensorBeans.values()) {
      if (feedback != session) {
        return;
      }
      Integer id = sensor.getId();
      if (session.levels.containsKey(id)) {
        continue;
      }
      try {
        Boolean active = station.refreshSensorStatus(sensor, () -> feedback == session);
        if (active != null && feedback == session && session.levels.putIfAbsent(id, active) == null
                && active && !subscribersWithoutCallback.contains(id) && subscribers.containsKey(id)) {
          // A preserved route needs to see an occupied sensor even when its
          // level matches the database value from before the interruption.
          notifySubscribers(new SensorEvent(sensor, true));
        }
      } catch (RuntimeException ex) {
        Logger.tag(TAG).warn("Could not read feedback sensor {}: {}", id, ex.getMessage());
      }
    }
    session.nextRetry = System.nanoTime() + FEEDBACK_RETRY_NANOS;
  }

  void handleGhost(SensorEvent event) {
    Integer sensorId = event.getSensorId();
    if (sensorId == null || !event.isActive()) {
      return;
    }

    List<BlockBean> blocks = PersistenceFactory.getService().getBlocks();
    for (BlockBean block : blocks) {
      if ((sensorId.equals(block.getMinSensorId()) || sensorId.equals(block.getPlusSensorId())) && block.getLocomotiveId() == null) {
        if (block.getBlockState() != BlockBean.BlockState.GHOST && block.getBlockState() != BlockBean.BlockState.OUT_OF_ORDER) {
          block.setBlockState(BlockBean.BlockState.GHOST);

          RailController controller = RailController.getInstance();
          controller.beginGhostRecovery(this);
          //Switch power OFF!
          JCS.getJcsCommandStation().switchPower(false);

          Tile tile = TileCache.findTile(block.getTileId());
          if (tile != null) {
            tile.setBlockState(BlockBean.BlockState.GHOST);
          } else {
            Logger.tag(TAG).warn("Can't find Tile " + block.getTileId());
          }
          //Also persist
          PersistenceFactory.getService().persist(block);
          controller.requestGhostStop(this);
          Logger.tag(TAG).warn("Ghost Detected! Sensor " + sensorId + " Value " + (event.isActive() ? "On" : "Off") + " in block " + block.getId() + " ...");
        }
        break;
      }
    }
  }

  boolean isGhostDetected() {
    return PersistenceFactory.getService().getGhostBlockCount() > 0;
  }

  void handleSensorEvent(SensorEvent event) {
    handleSensorEvent(feedback, event);
  }

  private void handleSensorEvent(FeedbackSession session, SensorEvent event) {
    if (session == null || feedback != session || event == null || event.getSensorBean() == null) {
      return;
    }
    Integer sensorId = event.getSensorId();

    if (sensorId != null) {
      // Always remember the current sensor level
      Boolean previous = session.levels.put(sensorId, event.isActive());
      if (feedback != session) {
        return;
      }
      Logger.trace("Event from Sensor " + event.getSensorId() + " " + (event.isActive() ? "On" : "Off") + " isChanged " + event.isChanged());

      if (event.isChanged() || (previous == null && event.isActive() && subscribers.containsKey(sensorId))) {
        Logger.tag(TAG).debug("Event from Sensor " + event.getSensorId() + " Value " + (event.isActive() ? "On" : "Off"));

        if (subscribersWithoutCallback.contains(event.getSensorId())) {
          Logger.tag(TAG).debug("Event from Sensor " + event.getSensorId() + " Value " + (event.isActive() ? "On" : "Off") + " will be ignored");
        } else if (subscribers.containsKey(event.getSensorId())) {
          Logger.trace(event.getSensorId() + " is subscribed in callback list...");
          notifySubscribers(event);
        } else {
          Logger.tag(TAG).debug("Event from Sensor " + event.getSensorId() + " Value " + (event.isActive() ? "On" : "Off") + " ...");
          handleGhost(event);
        }
      }
    }
  }

  void notifySubscribers(SensorEvent event) {
    List<SensorEventCallback> callbacks = subscribers.get(event.getSensorId());
    if (callbacks != null && !callbacks.isEmpty()) {
      for (SensorEventCallback callback : callbacks) {
        try {
          callback.onEvent(event);
        } catch (Exception e) {
          Logger.tag(TAG).error("Error processing event from Sensor " + event.getSensorId() + " " + (event.isActive() ? "On" : "Off") + ": " + e.getMessage());
        }
      }
    }
  }

  /**
   * Called by the Command station when a sensor value is changed
   *
   * @param sensorEvent
   */
  @Override
  public void onSensorChange(SensorEvent event) {
    FeedbackSession session = feedback;
    if (session != null && event != null && !event.isStatusRead()) {
      // The refresh worker applies its own validated readings directly to the
      // current session. Status echoes only update the database and UI.
      session.events.offer(event);
    }
  }

  private void readFeedback() {
    try {
      while (!stopRequested) {
        FeedbackSession session = feedback;
        if (session != null) {
          if (!session.initialRefreshComplete) {
            registerAllSensors(session);
          } else if (System.nanoTime() - session.nextRetry >= 0
                  && !session.levels.keySet().containsAll(sensorBeans.keySet())) {
            refreshUnknownSensors(session);
          }
        }
        TimeUnit.MILLISECONDS.sleep(100);
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    } finally {
      if (!stopRequested) {
        stopMonitor();
      }
    }
  }

  @Override
  public void run() {
    var station = JCS.getJcsCommandStation();
    Thread reader = new Thread(getThreadGroup(), this::readFeedback, "RC-FEEDBACK-READER");
    reader.setDaemon(true);
    station.addAllSensorEventsListener(this);
    running = !stopRequested;
    reader.start();
    try {
      while (!stopRequested) {
        FeedbackSession session = feedback;
        if (session == null) {
          TimeUnit.MILLISECONDS.sleep(100);
          continue;
        }
        SensorEvent event = session.events.poll(100, TimeUnit.MILLISECONDS);
        if (event != null) {
          handleSensorEvent(session, event);
        }
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    } finally {
      running = false;
      feedback = null;
      reader.interrupt();
      subscribers.clear();
      subscribersWithoutCallback.clear();
      sensorBeans.clear();
      station.removeAllSensorEventsListener(this);
      Logger.tag(TAG).trace("SensorMonitor Finished.");
    }
  }

}
