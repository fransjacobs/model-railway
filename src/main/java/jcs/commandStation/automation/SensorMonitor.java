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

  private final BlockingQueue<SensorEvent> eventQueue;

  private final Map<Integer, List<SensorEventCallback>> subscribers;
  private final Set<Integer> subscribersWithoutCallback;

  private final Map<Integer, SensorBean> sensorBeans;
  // Current physical/logical level of every known sensor
  private final Map<Integer, Boolean> sensorStates;

  private volatile boolean running = false;
  private volatile boolean stopRequested = false;
  private volatile boolean connectionAvailable = true;
  private volatile boolean refreshRequested = false;

  public SensorMonitor() {
    this(null);
  }

  public SensorMonitor(ThreadGroup threadGroup) {
    super(threadGroup, "RC-SENSOR-MONITOR");

    eventQueue = new LinkedBlockingQueue<>();
    subscribers = new ConcurrentHashMap<>();
    subscribersWithoutCallback = ConcurrentHashMap.newKeySet();
    sensorBeans = new ConcurrentHashMap<>();
    sensorStates = new ConcurrentHashMap<>();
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
    if (sensorId == null) {
      return false;
    }

    return Boolean.TRUE.equals(sensorStates.get(sensorId));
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

  void suspendForConnectionLoss() {
    connectionAvailable = false;
    refreshRequested = false;
    eventQueue.clear();
    // Keep subscribers intact: each dispatcher is paused in its current state
    // and still needs the sensors for its reserved route after reconnect.
  }

  void resumeAfterConnectionRestored() {
    if (stopRequested) {
      return;
    }
    eventQueue.clear();
    connectionAvailable = true;
    refreshRequested = true;
  }

  void stopMonitor() {
    Logger.tag(TAG).trace("Stopping Monitor...");
    this.stopRequested = true;
    this.running = false;
    interrupt(); // Wake a thread blocked in eventQueue.poll() promptly.
  }

  boolean isRunning() {
    return this.running;
  }

  //Obtain the current Sensor values
  void refreshAllSensorValues() {
    List<SensorBean> sensors = PersistenceFactory.getService().getAssignedSensors();
    for (SensorBean sb : sensors) {
      if (stopRequested || !connectionAvailable) {
        break;
      }
      if (sb.getId() != null) {
        JCS.getJcsCommandStation().getSensorStatus(sb);
      }
    }
    Logger.tag(TAG).debug("Refreshed " + sensors.size() + " sensor values");
  }

  void registerAllSensors() {
    //Use only assigned sensors, ignore sensors which are not assigned to a Tile
    //First refresh the sensors...
    refreshAllSensorValues();

    List<SensorBean> sensors = PersistenceFactory.getService().getAssignedSensors();
    for (SensorBean sb : sensors) {
      if (stopRequested) {
        break;
      }
      if (sb.getId() != null) {
        sensorBeans.put(sb.getId(), sb);
        sensorStates.put(sb.getId(), sb.isActive());
      }
    }
    Logger.trace("Registered " + sensorBeans.size() + " sensors");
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
    if (!connectionAvailable || event == null || event.getSensorBean() == null) {
      return;
    }
    Integer sensorId = event.getSensorId();

    if (sensorId != null) {
      // Always remember the current sensor level
      sensorStates.put(sensorId, event.isActive());
      Logger.trace("Event from Sensor " + event.getSensorId() + " " + (event.isActive() ? "On" : "Off") + " isChanged " + event.isChanged());

      if (event.isChanged()) {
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
  public void onSensorChange(SensorEvent sensorEvent) {
    if (sensorEvent != null && !stopRequested && connectionAvailable) {
      this.eventQueue.offer(sensorEvent);
    }
  }

  //The sensorMonitor thread is started with each new session of the RailWayController.
  //When the Sensor Monitor initialized first register all (bound) sensors on the layout.
  @Override
  public void run() {
    //Make sure for a clean start
    subscribers.clear();
    eventQueue.clear();
    sensorBeans.clear();
    sensorStates.clear();

    registerAllSensors();
    //Subsribe to the command station as SensorEventListener 
    JCS.getJcsCommandStation().addAllSensorEventsListener(this);

    Logger.trace("SensorMonitor is watching " + sensorBeans.size());

    running = !stopRequested;
    try {
      while (running && !stopRequested) {
        if (refreshRequested && connectionAvailable) {
          refreshRequested = false;
          refreshAllSensorValues();
        }
        SensorEvent event = eventQueue.poll(100, TimeUnit.MILLISECONDS);
        if (event != null) {
          handleSensorEvent(event);
        }
      }
    } catch (InterruptedException ex) {
      Logger.trace("Interrupted");
      Thread.currentThread().interrupt();
    } finally {
      running = false;
      subscribers.clear();
      subscribersWithoutCallback.clear();
      sensorBeans.clear();
      sensorStates.clear();
      JCS.getJcsCommandStation().removeAllSensorEventsListener(this);
      Logger.tag(TAG).trace("SensorMonitor Finished.");
    }
  }

}
