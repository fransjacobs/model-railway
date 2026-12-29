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
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import jcs.JCS;
import static jcs.commandStation.automation.RailControllerCommand.CMD_ADD_LOC;
import static jcs.commandStation.automation.RailControllerCommand.CMD_FIRE_STATUS_LST;
import static jcs.commandStation.automation.RailControllerCommand.CMD_REMOVE_LOC;
import static jcs.commandStation.automation.RailControllerCommand.CMD_RESET;
import static jcs.commandStation.automation.RailControllerCommand.CMD_RESTORE_FUNC;
import static jcs.commandStation.automation.RailControllerCommand.CMD_START;
import static jcs.commandStation.automation.RailControllerCommand.CMD_START_ALL_LOC;
import static jcs.commandStation.automation.RailControllerCommand.CMD_START_LOC;
import static jcs.commandStation.automation.RailControllerCommand.CMD_STOP;
import static jcs.commandStation.automation.RailControllerCommand.CMD_STOP_LOC;
import jcs.entities.BlockBean;
import jcs.entities.BlockBean.BlockState;
import static jcs.entities.BlockBean.BlockState.LOCKED;
import jcs.entities.CommandStationBean;
import jcs.entities.FunctionBean;
import jcs.entities.LocomotiveBean;
import jcs.entities.LocomotiveBean.Direction;
import jcs.entities.RouteBean;
import jcs.persistence.PersistenceFactory;
import jcs.ui.layout.tiles.Tile;
import jcs.ui.layout.tiles.TileCache;
import org.tinylog.Logger;

/**
 * The RailController is the core engine for automatic driving.<br>
 * Before the first locomotive can run automatically a few preconditions are necessary.<br>
 * The Layout need to be drawn, all blocks should be defined, all sensors are linked with blocks and the layout is routed.<br>
 *
 * When the RailwayContraller is instantiated for the first time the following tasks are performed:<br>
 * - The CommandExecution Thread is started. All Commands are executed in a background thread.<br>
 * - On first instantiation the last function settings of all locomotives are restored.<br>
 *
 * When the automatic driving is enabled:<br>
 * - The SensorMonitor Thread is started. The SensorMonitor will check the status of the sensor during the Automatic driving.<br>
 * - The (Locomotive)Dispatchers are (re)created for every Locomotive on the track.<br>
 * - The Status listeners are notified.<br>
 *
 * When a/all Locomotives is/are started the following events should happen: - The dispatcher for the Locomotive of choice should be started.<br>
 *
 * The Dispatcher is run in this Thread.<br>
 * The RailController has it own Monitor Thread: RailwayControllerMonitorThread.<br>
 * This moditorThread takes car of watching for ghost during automatic driving.
 *
 */
public final class RailController {

  private static RailController instance;

  private final ThreadGroup threadGroup;
  private CommandStationBean commandStationBean;
  private volatile SensorMonitor sensorMonitor = null;

  private final BlockingQueue<RailControllerCommand> actionCommandQueue;

  private final CommandExecuter commandExecuter;

  private final Map<Long, Dispatcher> dispatchers; // Keyed by the persisted locomotive ID.

  private static final Semaphore semaphore = new Semaphore(1);

  private final List<RailControllerStatusListener> railwayStatusListeners;

  final static long THREADSTART_TIMEOUT = 2000L;

  final static long ALL_DISPATCHER_STOPPING_TIMEOUT = 600000L;

  private volatile boolean automodeOn = false;
  private volatile boolean suspendedForConnectionLoss = false;

  private volatile String status;
  private volatile boolean ghostRecovery;

  private boolean functionsRestored;

  public static final String PENDING = "automode.pending";
  public static final String STOPPING = "automode.stopping";
  public static final String STOPPED = "automode.stopped";
  public static final String STARTED = "automode.started";

  public static final String TAG = "RAIL_CONTROLLER";

  private RailController() {
    threadGroup = new ThreadGroup("RAILWAY-CONTROLLER");
    dispatchers = new ConcurrentHashMap<>();
    railwayStatusListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    actionCommandQueue = new LinkedBlockingQueue();
    commandExecuter = new CommandExecuter(actionCommandQueue);
    status = PENDING;
  }

  /**
   * There can only be one Railway Controller.<br>
   *
   * @return the instance of the RailController
   */
  public synchronized static RailController getInstance() {
    if (instance == null) {
      instance = new RailController();

      //Start the command queue
      if (!instance.commandExecuter.isRunning()) {
        instance.commandExecuter.start();
      }
    }
    return instance;
  }

  void restoreLocomotiveDirectionAndFunctions() {
    List<LocomotiveBean> onTrackLocomotives = getOnTrackLocomotives();
    Logger.tag(TAG).debug("Restoring direction and functions for " + onTrackLocomotives.size() + " locomotives");

    for (LocomotiveBean locomotive : onTrackLocomotives) {
      List<FunctionBean> functions = new LinkedList<>(locomotive.getFunctions().values());
      for (FunctionBean function : functions) {
        JCS.getJcsCommandStation().changeLocomotiveFunction(function.isOn(), function.getNumber(), locomotive);
      }
      // Also restore the direction
      Direction storedDirection = locomotive.getDirection();
      JCS.getJcsCommandStation().changeLocomotiveDirection(storedDirection, locomotive);
    }
  }

  ThreadGroup getThreadGroup() {
    return threadGroup;
  }

  /**
   * Commands are executed by the controllerThread.<br>
   * Commands are passed through via a queue.
   *
   * @param command the command to execute
   */
  private void enqueCommand(RailControllerCommand command) {
    actionCommandQueue.offer(command);
  }

  void pause(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      Logger.error(ex);
    }
  }

  boolean startAutoMode() {
    if (STOPPING.equals(status) || ghostRecovery) {
      return false;
    }
    if (suspendedForConnectionLoss
            || !JCS.getJcsCommandStation().isConnected()
            || !JCS.getJcsCommandStation().isPowerOn()) {
      Logger.tag(TAG).warn("Can't start Automode: command station is unavailable");
      fireStatusListeners(STOPPED);
      return false;
    }

    commandStationBean = JCS.getJcsCommandStation().getCommandStationBean();
    if (sensorMonitor != null && sensorMonitor.isRunning()) {
      if (automodeOn) {
        Logger.trace("Already running");
        return true;
      }

      // The monitor remained alive while the command station was
      // disconnected. Restart dispatchers only after an explicit user action.
      automodeOn = true;
      prepareAllDispatchers();
      if (suspendedForConnectionLoss) {
        return false;
      }
      Logger.tag(TAG).debug("Railway Controller Auto Drive resumed with " + dispatchers.size() + " Dispatchers");
      fireStatusListeners(STARTED);
      return true;
    }

    sensorMonitor = new SensorMonitor(threadGroup);

    long now = System.currentTimeMillis();
    long start = now;
    long timeout = now + THREADSTART_TIMEOUT;

    sensorMonitor.start();

    // On the first session restore the saved locomotive functions.
    boolean restoreFunctionsEverySession = Boolean.parseBoolean("restore.functions.every.session");
    if (!functionsRestored || restoreFunctionsEverySession) {
      restoreLocomotiveDirectionAndFunctions();
      functionsRestored = true;
    }

    boolean monitorStarted = sensorMonitor.isRunning();
    while (!monitorStarted && now < timeout) {
      monitorStarted = sensorMonitor.isRunning();
      now = System.currentTimeMillis();
    }

    Logger.trace("SensorMonitor Initialized in " + (now - start) + " ms...");
    // A connection loss might have happened during sensor initialization.
    if (suspendedForConnectionLoss || !JCS.getJcsCommandStation().isConnected()) {
      sensorMonitor.stopMonitor();
      return false;
    }
    automodeOn = true;

    if (suspendedForConnectionLoss) {
      sensorMonitor.stopMonitor();
      return false;
    }

    // TODO: Do this every time the Automode is started or just once?
    // restoreLocomotiveFunctions();
    if (suspendedForConnectionLoss) {
      return false;
    }
    prepareAllDispatchers();
    if (suspendedForConnectionLoss) {
      // Emergency suspension has already been requested.
      // Never advertise STARTED after the controller was lost.
      return false;
    }

    Logger.tag(TAG).debug("Railway Controller Auto Drive initialized with " + dispatchers.size() + " Dispatchers");
    fireStatusListeners(STARTED);
    return automodeOn;
  }

  public boolean isAutoModeActive() {
    return this.automodeOn;
  }

  void setAutomodeOn(boolean automodeOn) {
    this.automodeOn = automodeOn;
  }

  void setSensorMonitor(SensorMonitor sensorMonitor) {
    this.sensorMonitor = sensorMonitor;
  }

  SensorMonitor getSensorMonitor() {
    return sensorMonitor;
  }

  public String getStatus() {
    return status;
  }

  void fireStatusListeners(String status) {
    this.status = status;
    List<RailControllerStatusListener> snapshot = new ArrayList<>(railwayStatusListeners);
    for (RailControllerStatusListener rcsl : snapshot) {
      rcsl.onControllerStatusChange(status);
    }
  }

  /**
   * Emergency suspension after the command station disappears.
   *
   * Unlike stopAutoMode(), this does not wait for sensors, clear dispatchers, reset routes or alter the persisted railway position. It deliberately does NOT send locomotive speed commands over a dead
   * link. The sensor monitor thread remains registered but ignores sensor events until the connection returns.
   *
   * After reconnection, the preserved dispatchers resume only to finish their current routes. Automatic route selection stays off until explicitly enabled again.
   */
  public void suspendForConnectionLoss() {
    if (suspendedForConnectionLoss) {
      return;
    }
    suspendedForConnectionLoss = true;
    ghostRecovery = false;
    boolean wasAutomodeOn = automodeOn;
    automodeOn = false;

    if (sensorMonitor == null && dispatchers.isEmpty() && !STARTED.equals(status)) {
      return;
    }

    Logger.tag(TAG).warn("Command station lost: disabling automatic route selection and preserving dispatcher routes");
    if (wasAutomodeOn) {
      fireStatusListeners(STOPPING);
    }

    for (Dispatcher dispatcher : new HashSet<>(dispatchers.values())) {
      dispatcher.suspendForConnectionLoss();
    }

    SensorMonitor monitor = sensorMonitor;
    if (monitor != null) {
      monitor.suspendForConnectionLoss();
    }

    // Keep the dispatcher registrations and current routes. On reconnect the
    // runners can finish those routes, but automodeOn remains false.
    if (wasAutomodeOn) {
      fireStatusListeners(STOPPED);
    }
  }

  /**
   * Resume sensor processing and the preserved dispatcher states.
   */
  public void connectionRestored() {
    SensorMonitor monitor = sensorMonitor;
    if (monitor != null) {
      monitor.resumeAfterConnectionRestored();
    }
    if (suspendedForConnectionLoss) {
      suspendedForConnectionLoss = false;
      for (Dispatcher dispatcher : new HashSet<>(dispatchers.values())) {
        dispatcher.resumeAfterConnectionRestored();
      }
      Logger.tag(TAG).info("Command station restored: resumed {} preserved dispatchers", dispatchers.size());
    }
  }

  // Called by the active monitor before issuing track STOP. No joins here.
  void beginGhostRecovery(SensorMonitor source) {
    if (sensorMonitor == source && !suspendedForConnectionLoss) {
      ghostRecovery = true;
      automodeOn = false;
    }
  }

  boolean isGhostRecovery() {
    return ghostRecovery;
  }

  void requestGhostStop(SensorMonitor source) {
    if (sensorMonitor == source && ghostRecovery) {
      enableAutomode(false);
    }
  }

  void stopAutoMode() {
    if (suspendedForConnectionLoss || STOPPING.equals(status)) {
      return;
    }
    automodeOn = false;
    fireStatusListeners(STOPPING);
    for (Dispatcher d : new HashSet<>(dispatchers.values())) {
      if (d.isLocomotiveStarted()) {
        d.stopLocomotive();
      }
    }
    checkAutoModeStopped();
  }

  private void checkAutoModeStopped() {
    if (suspendedForConnectionLoss || !STOPPING.equals(status)
            || isAnyDispatcherRunning()) {
      return;
    }
    SensorMonitor monitor = sensorMonitor;
    if (monitor != null) {
      if (monitor.isRunning()) {
        monitor.stopMonitor();
      }
      if (monitor.isAlive()) {
        return; // Let the monitor finish on its own thread.
      }
    }
    if (suspendedForConnectionLoss || sensorMonitor != monitor) {
      return;
    }
    sensorMonitor = null;
    dispatchers.clear();
    ghostRecovery = false;
    fireStatusListeners(STOPPED);
  }

  synchronized void addDispatcher(LocomotiveBean locomotiveBean) {
    if (isOnTrack(locomotiveBean)) {
      registerDispatcher(locomotiveBean);
    }
  }

  private Dispatcher registerDispatcher(LocomotiveBean locomotive) {
    Dispatcher dispatcher = dispatchers.computeIfAbsent(locomotive.getId(), id -> new Dispatcher(this, locomotive));
    dispatcher.enable();
    return dispatcher;
  }

  public synchronized void prepareAllDispatchers() {
    Logger.trace("Preparing Dispatchers for all on track locomotives...");

    if (commandStationBean == null) {
      commandStationBean = JCS.getJcsCommandStation().getCommandStationBean();
    }

    Set<Long> onTrackIds = new HashSet<>();
    for (LocomotiveBean locomotive : getOnTrackLocomotives()) {
      registerDispatcher(locomotive);
      onTrackIds.add(locomotive.getId());
    }
    dispatchers.keySet().retainAll(onTrackIds);
  }

  public void enableAutomode(boolean flag) {
    if (flag) {
      if (STOPPING.equals(status) || ghostRecovery) {
        return;
      }
      // Only an explicit user action AFTER the station is back can release
      // the connection-loss suspension.
      if (!JCS.getJcsCommandStation().isConnected()) {
        Logger.tag(TAG).warn("Cannot enable Automode without command station");
        return;
      }
      suspendedForConnectionLoss = false;
      enqueCommand(new RailControllerCommand(CMD_START));
    } else {
      enqueCommand(new RailControllerCommand(CMD_STOP));
    }
  }

  public void startLocomotive(LocomotiveBean locomotiveBean) {
    enqueCommand(new RailControllerCommand(CMD_START_LOC, locomotiveBean));
  }

  public void startLocomotive(LocomotiveBean locomotiveBean, boolean force) {
    enqueCommand(new RailControllerCommand(CMD_START_LOC, locomotiveBean, force));
  }

  public void stopLocomotive(LocomotiveBean locomotiveBean) {
    enqueCommand(new RailControllerCommand(CMD_STOP_LOC, locomotiveBean));
  }

  public void removeLocomotive(LocomotiveBean locomotiveBean) {
    enqueCommand(new RailControllerCommand(CMD_REMOVE_LOC, locomotiveBean));
  }

  public void addLocomotive(LocomotiveBean locomotiveBean) {
    enqueCommand(new RailControllerCommand(CMD_ADD_LOC, locomotiveBean));
  }

  public void restoreFunctions() {
    enqueCommand(new RailControllerCommand(CMD_RESTORE_FUNC));
  }

  public synchronized void startAllLocomotives() {
    enqueCommand(new RailControllerCommand(CMD_START_ALL_LOC));
  }

  public void reset() {
    enqueCommand(new RailControllerCommand("reset"));
  }

  public boolean isSensorMonitorThreadStopped() {
    if (sensorMonitor != null) {
      return !sensorMonitor.isRunning();
    } else {
      return true;
    }
  }

  public boolean isRunning(LocomotiveBean locomotive) {
    Dispatcher dispatcher = getDispatcher(locomotive);
    return dispatcher != null && dispatcher.isLocomotiveStarted();
  }

  boolean isAnyDispatcherRunning() {
    boolean isRunning = false;
    Set<Dispatcher> snapshot = new HashSet<>(dispatchers.values());
    for (Dispatcher ld : snapshot) {
      isRunning = ld.isLocomotiveStarted();
      if (isRunning) {
        return isRunning;
      }
    }
    return isRunning;
  }

  public int getRunningDispatcherCount() {
    Set<Dispatcher> snapshot = new HashSet<>(dispatchers.values());
    int runningCount = 0;
    for (Dispatcher ld : snapshot) {
      if (ld.isLocomotiveStarted()) {
        runningCount++;
      }
    }
    return runningCount;
  }

  synchronized void removeDispatcher(LocomotiveBean locomotiveBean) {
    Dispatcher dispatcher = getDispatcher(locomotiveBean);
    if (dispatcher == null) {
      return;
    }
    if (dispatcher.isLocomotiveStarted()) {
      Logger.tag(TAG).warn("Stop the dispatcher before removing it");
      return;
    }
    if (dispatchers.remove(locomotiveBean.getId(), dispatcher)) {
      dispatcher.removeAllStateEventListeners();
      Logger.tag(TAG).trace("Removed dispatcher for locomotive {} (id {})", locomotiveBean.getName(), locomotiveBean.getId());
    }
  }

  public synchronized void removeDispatchers() {
    if (isAnyDispatcherRunning()) {
      Logger.tag(TAG).warn("Stop Automode before removing dispatchers");
      return;
    }
    Logger.tag(TAG).trace("Removing all Dispatchers...");

    for (Dispatcher dispatcher : dispatchers.values()) {
      dispatcher.stopLocomotive();
    }

    dispatchers.clear();

    enqueCommand(new RailControllerCommand(CMD_FIRE_STATUS_LST, "all.dispatchers.removed"));
  }

  void startDispatcher(LocomotiveBean locomotiveBean) {
    startDispatcher(locomotiveBean, "false");
  }

  synchronized void startDispatcher(LocomotiveBean locomotiveBean, String status) {
    if (!isAutoModeActive() || STOPPING.equals(this.status)) {
      return;
    }
    Dispatcher dispatcher = getDispatcher(locomotiveBean);
    if (dispatcher == null && isOnTrack(locomotiveBean)) {
      dispatcher = registerDispatcher(locomotiveBean);
    }
    if (dispatcher != null && !dispatcher.isLocomotiveStarted()) {
      Logger.tag(TAG).debug("Starting dispatcher for locomotive {} (id {})", locomotiveBean.getName(), locomotiveBean.getId());
      dispatcher.startLocomotive("true".equals(status));
    }
  }

  synchronized void stopDispatcher(LocomotiveBean locomotiveBean) {
    Dispatcher dispatcher = getDispatcher(locomotiveBean);
    if (dispatcher != null && dispatcher.isLocomotiveStarted()) {
      dispatcher.stopLocomotive();
      Logger.tag(TAG).debug("Requested stop for locomotive {} (id {})", locomotiveBean.getName(), locomotiveBean.getId());
    }
  }

  synchronized void startLocomotives() {
    List<LocomotiveBean> locos = getOnTrackLocomotives();
    for (LocomotiveBean loc : locos) {
      startDispatcher(loc);
    }
  }

  public void resetDispatcher(LocomotiveBean locomotiveBean) {
    Dispatcher dispatcher = getDispatcher(locomotiveBean);
    if (dispatcher != null) {
      dispatcher.reset();
      Logger.tag(TAG).debug("Reset dispatcher for locomotive {} (id {})", locomotiveBean.getName(), locomotiveBean.getId());
    } else if (locomotiveBean != null) {
      Logger.tag(TAG).warn("No dispatcher for locomotive {} (id {})", locomotiveBean.getName(), locomotiveBean.getId());
    }
  }

  synchronized void resetStates() {
    Logger.tag(TAG).trace("Resetting RailController...");
    if (!suspendedForConnectionLoss && (sensorMonitor != null || isAnyDispatcherRunning())) {
      stopAutoMode();
      Logger.tag(TAG).warn("Reset deferred: wait for Automode STOPPED, then request reset again");
      return;
    }
    if (isAnyDispatcherRunning()) {
      Logger.tag(TAG).warn("Reset refused: dispatchers still running");
      return;
    }

    List<RouteBean> routes = PersistenceFactory.getService().getRoutes();
    int lockedCounter = 0;
    for (RouteBean route : routes) {
      if (route.isLocked()) {
        route.setLocked(false);
        PersistenceFactory.getService().persist(route);
        lockedCounter++;
      }
    }
    Logger.tag(TAG).debug("Unlocked " + lockedCounter + " routes out of " + routes.size());

    // Reset route
    int occupiedBlockCounter = 0;
    int freeBlockCounter = 0;
    List<BlockBean> blocks = PersistenceFactory.getService().getBlocks();

    for (BlockBean block : blocks) {
      Tile tile = TileCache.findTile(block.getTileId());
      if (block.getLocomotiveId() != null && block.getBlockState() != null) {
        if (BlockState.OCCUPIED == block.getBlockState()) {
          occupiedBlockCounter++;
        }
        switch (block.getBlockState()) {
          case LOCKED, INBOUND -> {
            //reserved block, reset!
            tile.setLocomotive(null);
            tile.setBlockState(BlockState.FREE);
            tile.setArrivalSuffix(null);
            freeBlockCounter++;
          }
          case OUTBOUND -> {
            //
            tile.setBlockState(BlockState.OCCUPIED);
            tile.setArrivalSuffix(null);
            occupiedBlockCounter++;
          }
          case OUT_OF_ORDER -> {
            //Keep as is
          }
          default -> {
            if (BlockState.OCCUPIED == block.getBlockState()) {
              //TODO...
              //tile.setArrivalSuffix(null);
              //arrival suffix should be set to the default also...
              occupiedBlockCounter++;
            }
          }
        }
      } else {
        BlockState blockState = block.getBlockState();
        if (!BlockState.OUT_OF_ORDER.equals(blockState)) {
          tile.setBlockState(BlockBean.BlockState.FREE);
          tile.setArrivalSuffix(null);
          freeBlockCounter++;
        } else {
          if (!blockState.equals(tile.getBlockState())) {
            tile.setBlockBean(block);
          }
        }
      }
      PersistenceFactory.getService().persist(tile.getBlockBean());
    }

    JCS.getJcsCommandStation().switchPower(true);
    Logger.tag(TAG).debug("Occupied blocks: " + occupiedBlockCounter + " Free blocks " + freeBlockCounter + " of total " + blocks.size() + " blocks");
  }

  public List<Dispatcher> getDispatchers() {
    return new ArrayList<>(dispatchers.values());
  }

  public Dispatcher getDispatcher(LocomotiveBean locomotiveBean) {
    Long id = locomotiveBean == null ? null : locomotiveBean.getId();
    return id == null ? null : getLocomotiveDispatcher(id);
  }

  /** Resolve the UID reported by the active command station. */
  public Dispatcher getDispatcher(int locUid) {
    CommandStationBean station = commandStationBean;
    if (station == null) {
      station = PersistenceFactory.getService().getDefaultCommandStation();
    }
    return station == null ? null : getDispatcher(PersistenceFactory.getService().getLocomotive(locUid, station.getId()));
  }

  /** Look up a dispatcher by the JCS locomotive ID. */
  public Dispatcher getLocomotiveDispatcher(long locId) {
    return dispatchers.get(locId);
  }

  public boolean isOnTrack(LocomotiveBean locomotiveBean) {
    return locomotiveBean != null && locomotiveBean.getId() != null
            && PersistenceFactory.getService().isOnTrack(locomotiveBean);
  }

  public List<LocomotiveBean> getOnTrackLocomotives() {
    return PersistenceFactory.getService().getOnTrackLocomotives();
  }

  public static boolean isGostDetected() {
    List<BlockBean> blocks = PersistenceFactory.getService().getBlocks();
    for (BlockBean bb : blocks) {
      if (BlockBean.BlockState.GHOST == bb.getBlockState()) {
        return true;
      }
    }
    return false;
  }

  public synchronized void addStatusListener(RailControllerStatusListener listener) {
    railwayStatusListeners.add(listener);
    Logger.trace("Status listeners: " + railwayStatusListeners.size());
  }

  public synchronized void removeStatusListener(RailControllerStatusListener listener) {
    railwayStatusListeners.remove(listener);
    Logger.trace("Status listeners: " + railwayStatusListeners.size());
  }

  public static boolean tryAquireLock() {
    return semaphore.tryAcquire();
  }

  public static void releaseLock() {
    semaphore.release();
  }

  public static int avialablePermits() {
    return semaphore.availablePermits();
  }

  private void executeCommand(RailControllerCommand event) {
    String command = event.getCommand();
    switch (command) {
      case CMD_RESTORE_FUNC -> {
        restoreLocomotiveDirectionAndFunctions();
      }
      case CMD_START -> {
        startAutoMode();
      }
      case CMD_STOP -> {
        stopAutoMode();
      }
      case CMD_START_LOC -> {
        startDispatcher(event.getLocomotiveBean(), event.getStatus());
      }
      case CMD_STOP_LOC -> {
        stopDispatcher(event.getLocomotiveBean());
      }
      case CMD_START_ALL_LOC -> {
        startLocomotives();
      }
      case CMD_REMOVE_LOC -> {
        removeDispatcher(event.getLocomotiveBean());
      }
      case CMD_ADD_LOC -> {
        addDispatcher(event.getLocomotiveBean());
      }
      case CMD_RESET -> {
        resetStates();
      }
      case CMD_FIRE_STATUS_LST -> {
        fireStatusListeners(event.getStatus());
      }
      default -> {
        Logger.warn("Unknown Command: " + command);
      }
    }
  }

  /**
   * An executer Thread to execute commands.
   */
  private class CommandExecuter extends Thread {

    private volatile boolean running;
    private final BlockingQueue<RailControllerCommand> eventQueue;

    public CommandExecuter(BlockingQueue eventQueue) {
      super(threadGroup, "RAILWAY-CONTROLLER-EXECUTER");
      this.eventQueue = eventQueue;
    }

    boolean isRunning() {
      return running;
    }

    @Override
    public void run() {
      running = true;
      Logger.trace("RailwayController Command Executer Thread Started...");
      fireStatusListeners(PENDING);

      while (isRunning()) {
        try {
          RailControllerCommand event = eventQueue.poll(100, TimeUnit.MILLISECONDS);
          if (event != null) {
            executeCommand(event);
          }
          checkAutoModeStopped();
        } catch (InterruptedException ex) {
          Logger.error(ex);
        }
      }

      Logger.trace("CommandExecuter Stopped...");
    }

  }
}
