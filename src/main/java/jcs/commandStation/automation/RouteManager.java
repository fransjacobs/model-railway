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

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import jcs.JCS;
import static jcs.commandStation.automation.RailController.TAG;
import jcs.commandStation.events.AccessoryEvent;
import jcs.commandStation.events.AccessoryEventListener;
import jcs.entities.AccessoryBean;
import jcs.entities.BlockBean;
import jcs.entities.LocomotiveBean;
import jcs.entities.LocomotiveBean.Direction;
import jcs.entities.RouteBean;
import jcs.entities.RouteElementBean;
import jcs.entities.TileBean;
import jcs.persistence.PersistenceFactory;
import jcs.ui.layout.tiles.Block;
import jcs.ui.layout.tiles.Tile;
import jcs.ui.layout.tiles.TileCache;
import org.tinylog.Logger;

/**
 * RouteManager is in charge of finding a route.
 */
class RouteManager {

  private volatile boolean switched;

  private static final ExecutorService NEXT_ROUTE_EXECUTOR = Executors.newSingleThreadExecutor(task -> {
    Thread thread = new Thread(task, "JCS-NEXT-ROUTE-RESERVATION");
    thread.setDaemon(true);
    return thread;
  });

  private static final ScheduledExecutorService NEXT_ROUTE_TIMER = Executors.newSingleThreadScheduledExecutor(task -> {
    Thread thread = new Thread(task, "JCS-NEXT-ROUTE-TIMER");
    thread.setDaemon(true);
    return thread;
  });

  private final Dispatcher dispatcher;
  private volatile boolean swapLocomotiveDirection;
  private volatile Direction logicalDirection;
  private volatile RouteBean route;

  RouteManager(Dispatcher dispatcher) {
    this.dispatcher = dispatcher;
  }

  boolean searchAndReserveRoute() {
    if (searchRoute()) {
      return reserveRoute();
    } else {
      return false;
    }
  }

  void searchAndReserveRouteAsync(Consumer<Boolean> completion) {
    NEXT_ROUTE_EXECUTOR.execute(() -> {
      boolean reserved = false;
      boolean lockAcquired = RailController.tryAquireLock();

      try {
        if (lockAcquired && isRoutePreparationActive() && searchRoute()) {
          reserved = reserveRoute();
        } else if (!lockAcquired) {
          Logger.tag(TAG).debug("Dispatcher {} could not acquire route-reservation lock; it will retry",
                  dispatcher.getName());
        }
      } catch (RuntimeException ex) {
        Logger.tag(TAG).error("Dispatcher {} failed to reserve a route: {}",
                dispatcher.getName(), ex.getMessage());
      } finally {
        if (lockAcquired) {
          RailController.releaseLock();
        }
      }

      completeAfterSwitchTime(route, reserved, completion);
    });
  }

  boolean searchRoute() {
    Logger.trace("Search a free route for {} ...", dispatcher.getName());
    swapLocomotiveDirection = false;
    route = null;
    LocomotiveBean locomotive = dispatcher.getLocomotiveBean();
    boolean commuter = locomotive.isCommuter();

    BlockBean departureBlock = PersistenceFactory.getService().getBlock(dispatcher.getDepartureBlockId());
    String departureSuffix = departureBlock.getDepartureSuffix();

    if (departureBlock.getLogicalDirection() == null) {
      departureBlock.setLogicalDirection(locomotive.getDirection().getDirection());
      PersistenceFactory.getService().persist(departureBlock);
    }

    logicalDirection = LocomotiveBean.Direction.get(departureBlock.getLogicalDirection());
    TileBean tileBean = PersistenceFactory.getService().getTileBean(departureBlock.getTileId());

    if (departureSuffix == null) {
      departureSuffix = Block.getDepartureSuffix(tileBean.getOrientation(), logicalDirection);
    }

    // First try current direction.
    List<RouteBean> routes = PersistenceFactory.getService().getRoutes(departureBlock.getId(), departureSuffix);
    List<RouteBean> checkedRoutes = filterUsableRoutes(routes, commuter);

    // Nothing usable in current direction.
    if (checkedRoutes.isEmpty() && commuter && departureBlock.isAllowDirectionChange()) {
      Direction reversedDirection = LocomotiveBean.toggle(logicalDirection);
      String reversedSuffix = "-".equals(departureSuffix) ? "+" : "-";

      Logger.tag(TAG).debug("Dispatcher {} no usable route in direction {}. Trying reverse direction {} suffix {}",
              dispatcher.getName(),
              logicalDirection,
              reversedDirection,
              reversedSuffix);

      List<RouteBean> reverseRoutes = PersistenceFactory.getService().getRoutes(departureBlock.getId(), reversedSuffix);
      List<RouteBean> reverseCheckedRoutes = filterUsableRoutes(reverseRoutes, commuter);

      if (!reverseCheckedRoutes.isEmpty()) {
        checkedRoutes = reverseCheckedRoutes;
        swapLocomotiveDirection = true;
      }
    }

    if (checkedRoutes.isEmpty()) {
      Logger.tag(TAG).debug("Dispatcher {} could not find a route", dispatcher.getName());
      return false;
    }

    int rIdx = 0;

    if (checkedRoutes.size() > 1) {
      rIdx = new Random().nextInt(checkedRoutes.size());
    }

    route = checkedRoutes.get(rIdx);

    Logger.tag(TAG).debug("Dispatcher {} Chosen route {}{}",
            dispatcher.getName(),
            route.toLogString(),
            swapLocomotiveDirection ? " after direction reversal" : "");

    return true;
  }

  private List<RouteBean> filterUsableRoutes(List<RouteBean> routes, boolean commuter) {
    List<RouteBean> checkedRoutes = new ArrayList<>();
    LocomotiveBean locomotive = dispatcher.getLocomotiveBean();

    int trainLenght;
    if (locomotive.getTrainLength() != null) {
      trainLenght = locomotive.getTrainLength();
    } else {
      trainLenght = 0;
    }

    for (RouteBean possibleRoute : routes) {
      String destinationTileId = possibleRoute.getToTileId();

      BlockBean destinationBlock = PersistenceFactory.getService().getBlockByTileId(destinationTileId);
      int blockLenght;
      if (destinationBlock.getBlockLength() != null) {
        blockLenght = destinationBlock.getBlockLength();
      } else {
        blockLenght = 0;
      }

      boolean plusInactive = !dispatcher.getSensorMonitor().isSensorActive(destinationBlock.getPlusSensorId());
      boolean minInactive = !dispatcher.getSensorMonitor().isSensorActive(destinationBlock.getMinSensorId());

      Logger.trace("Block {} plus sensor {} bean={} live={}, min sensor {} bean={} live={}",
              destinationBlock.getId(),
              destinationBlock.getPlusSensorId(),
              destinationBlock.getPlusSensorBean().isActive(),
              dispatcher.getSensorMonitor().isSensorActive(destinationBlock.getPlusSensorId()),
              destinationBlock.getMinSensorId(),
              destinationBlock.getMinSensorBean().isActive(),
              dispatcher.getSensorMonitor().isSensorActive(destinationBlock.getMinSensorId())
      );

      boolean allowedBlock = isAllowed(destinationBlock.isAllowCommuterOnly(), destinationBlock.isAllowNonCommuterOnly(), commuter);
      boolean allowedRoute = isAllowed(possibleRoute.isAllowCommuterOnly(), possibleRoute.isAllowNonCommuterOnly(), commuter);

      Logger.tag(TAG).trace("Destination {} Commuter: {} Permission- Block: {} Route: {}  + sensor: {} - sensor: {} length: {} TrainLength {}",
              destinationBlock.getId(),
              commuter,
              allowedBlock,
              allowedRoute,
              plusInactive ? "Free" : "Occupied",
              minInactive ? "Free" : "Occupied",
              blockLenght,
              trainLenght);

      boolean trainFitInBlock;
      if (trainLenght > 0 && blockLenght > 0) {
        trainFitInBlock = trainLenght <= blockLenght;
      } else {
        trainFitInBlock = true;
      }

      if (plusInactive && minInactive && allowedBlock && allowedRoute && trainFitInBlock && routeNotOverlapped(possibleRoute)) {
        checkedRoutes.add(possibleRoute);
        Logger.tag(TAG).debug("Dispatcher {} Route {} added as candidate.", this.dispatcher.getName(), possibleRoute.getId());
      }
    }

    return checkedRoutes;
  }

  boolean reserveRoute() {
    if (route == null) {
      return false;
    }
    Logger.trace("Reserving route {}", route);

    if (routeNotOverlapped(route)) {
      route.setLocked(true);
      PersistenceFactory.getService().persistRouteOnly(route);

      //Reserve the destination
      String destinationTileId = route.getToTileId();
      String arrivalSuffix = route.getToSuffix();
      String departureSuffix = route.getFromSuffix();

      LocomotiveBean locomotive = dispatcher.getLocomotiveBean();
      Logger.tag(TAG).debug("Destination: {} Arrival on the {} side of the block {}. Loco direction: {}", destinationTileId, arrivalSuffix, destinationTileId, locomotive.getDirection().getDirection());

      BlockBean departureBlock = PersistenceFactory.getService().getBlockByTileId(route.getFromTileId());
      departureBlock.setBlockState(BlockBean.BlockState.OCCUPIED);
      departureBlock.setDepartureSuffix(route.getFromSuffix());

      BlockBean destinationBlock = PersistenceFactory.getService().getBlockByTileId(route.getToTileId());
      destinationBlock.setBlockState(BlockBean.BlockState.LOCKED);
      destinationBlock.setLocomotive(locomotive);
      destinationBlock.setArrivalSuffix(arrivalSuffix);
      destinationBlock.setLogicalDirection(locomotive.getDirection().getDirection());

      // Set Turnouts in the right state
      List<RouteElementBean> turnouts = getTurnouts(route);
      Logger.tag(TAG).debug("Dispatcher {} There are {} turnouts in route {}", dispatcher.getName(), turnouts.size(), route.getId());

      for (RouteElementBean reb : turnouts) {
        AccessoryBean.AccessoryValue av = reb.getAccessoryValue();
        AccessoryBean turnout = reb.getTileBean().getAccessoryBean();

        Logger.trace("Setting Turnout {}, [{}] to: {}", turnout.getName(), turnout.getAddress(), av.getValue());
        switchAccessory(turnout, av);

        //TODO: configurable wait time between commanding
        pause(150);
      }
      Logger.trace("Turnouts set for {}", route);

      //Now that we have reserved the route lets determine which sensors are playing a role.
      //On the departure side we have the OccupiedSensor, i.e. the IN sensor when arriving.
      //The exit sensor i.e the last sensor to leave the departure block.
      if ("+".equals(departureSuffix)) {
        dispatcher.setOccupationSensorId(departureBlock.getMinSensorId());
        dispatcher.setExitSensorId(departureBlock.getPlusSensorId());
      } else {
        dispatcher.setOccupationSensorId(departureBlock.getPlusSensorId());
        dispatcher.setExitSensorId(departureBlock.getMinSensorId());
      }

      //On the destination side we have the enterSensor end the IN sensor.
      //From which side on the block is the train expected to arrive?
      //Integer enterSensorId, inSensorId;
      if ("+".equals(arrivalSuffix)) {
        dispatcher.setEnterSensorId(destinationBlock.getPlusSensorId());
        dispatcher.setInSensorId(destinationBlock.getMinSensorId());
      } else {
        dispatcher.setEnterSensorId(destinationBlock.getMinSensorId());
        dispatcher.setInSensorId(destinationBlock.getPlusSensorId());
      }

      Logger.tag(TAG).debug("Dispatcher " + dispatcher.getName() + " Departure: " + departureBlock.getId() + " Occupancy Sensor: " + dispatcher.getOccupationSensorId() + " Exit Sensor: " + dispatcher.getExitSensorId());
      Logger.tag(TAG).debug("Dispatcher " + dispatcher.getName() + " Destination: " + destinationBlock.getId() + " Enter Sensor: " + dispatcher.getEnterSensorId() + " In Sensor: " + dispatcher.getInSensorId());

      showRoute(route, Color.green);
      Logger.tag(TAG).debug("Dispatcher {} Route {} Locked", dispatcher.getName(), route);

      if (swapLocomotiveDirection) {
        Direction newDir = LocomotiveBean.toggle(logicalDirection);
        Logger.tag(TAG).trace("Swapping direction of {} from: {} Swap to: {}", dispatcher.getName(), logicalDirection, newDir);
        Logger.tag(TAG).trace("Changing Direction to: {}", newDir);
        dispatcher.changeLocomotiveDirection(newDir);
        //Wait a while to let the command station executing the command
        pause(250);
        swapLocomotiveDirection = false;
      }

      PersistenceFactory.getService().persist(departureBlock);
      PersistenceFactory.getService().persist(destinationBlock);

      dispatcher.showBlockState(departureBlock);
      dispatcher.showBlockState(destinationBlock);
      dispatcher.setRouteBean(route);

      return true;
    } else {
      //Can't lock route
      route.setLocked(false);
      Logger.tag(TAG).debug("Dispatcher {} Route: {} NOT Locked", dispatcher.getName(), route);
      dispatcher.setRouteBean(null);
      swapLocomotiveDirection = false;
      return false;
    }
  }

  Integer getEstimatedSwitchTime(RouteBean route) {
    Integer ast = PersistenceFactory.getService().getAverageAccessorySwitchTime(route);
    Logger.trace("Estimated Switchtime for route {}: {}", route.getId(), ast);
    return ast;
  }

  private boolean isSensorFree(Integer sensorId) {
    return sensorId == null || !dispatcher.getSensorMonitor().isSensorActive(sensorId);
  }

  private boolean isNextRouteAvailable(RouteBean route, boolean commuter, int trainLenght) {
    BlockBean destination = PersistenceFactory.getService().getBlockByTileId(route.getToTileId());
    int blockLenght;
    if (destination.getBlockLength() != null) {
      blockLenght = destination.getBlockLength();
    } else {
      blockLenght = 0;
    }

    boolean plusFree = isSensorFree(destination.getPlusSensorId());
    boolean minFree = isSensorFree(destination.getMinSensorId());

    boolean allowedBlock = isAllowed(destination.isAllowCommuterOnly(), destination.isAllowNonCommuterOnly(), commuter);
    boolean allowedRoute = isAllowed(route.isAllowCommuterOnly(), route.isAllowNonCommuterOnly(), commuter);

    boolean trainFitInBlock;
    if (trainLenght > 0 && blockLenght > 0) {
      trainFitInBlock = trainLenght <= blockLenght;
    } else {
      trainFitInBlock = true;
    }

    return plusFree && minFree && allowedBlock && allowedRoute && trainFitInBlock && nextRouteNotOverlapped(route);
  }

  RouteBean selectRandomRoute(List<RouteBean> candidates) {
    //Randomly pick a nextRoute in case multiple routes are found...
    int rIdx = 0;
    if (candidates.size() > 1) {
      //Choose randomly the nextRoute
      Random random = new Random();
      for (int i = 0; i < 10; i++) {
        //Seed a bit....
        random.ints(0, candidates.size()).findFirst();
      }
      rIdx = random.ints(0, candidates.size()).findFirst().getAsInt();
    }

    RouteBean nextRoute = null;
    if (!candidates.isEmpty()) {
      nextRoute = candidates.get(rIdx);
      Logger.tag(TAG).debug("Dispatcher {} found next route {}", dispatcher.getName(), nextRoute.toLogString());
    } else {
      Logger.tag(TAG).debug("Dispatcher {} next route not available...", dispatcher.getName());
    }
    return nextRoute;
  }

  RouteBean findNextRoute() {
    Logger.trace("Search a free next route for {}...", dispatcher.getLocomotiveBean().getName());
    BlockBean departureBlock = dispatcher.getDestinationBlock();
    LocomotiveBean locomotive = dispatcher.getLocomotiveBean();
    LocomotiveBean.Direction nextLogicalDirection = locomotive.getDirection();
    boolean commuter = locomotive.isCommuter();
    int trainLenght;
    if (locomotive.getTrainLength() != null) {
      trainLenght = locomotive.getTrainLength();
    } else {
      trainLenght = 0;
    }

    TileBean tileBean = PersistenceFactory.getService().getTileBean(departureBlock.getTileId());
    String departureSuffix = departureBlock.getDepartureSuffix();

    if (departureSuffix == null) {
      departureSuffix = Block.getDepartureSuffix(tileBean.getOrientation(), nextLogicalDirection);
    }

    Logger.tag(TAG).debug("Dispatcher {} is entering block {}. Direction {}. DepartureSuffix {} searching next route...", dispatcher.getName(), departureBlock.getId(), nextLogicalDirection.getDirection(), departureSuffix);

    List<RouteBean> routes = PersistenceFactory.getService().getRoutes(departureBlock.getId(), departureSuffix);
    List<RouteBean> candidates = new ArrayList<>();

    for (RouteBean nextRoute : routes) {
      if (isNextRouteAvailable(nextRoute, commuter, trainLenght)) {
        candidates.add(nextRoute);
      }
    }

    return selectRandomRoute(candidates);
  }

  void validateAndReserveNextRouteAsync(RouteBean candidateRoute, Consumer<Boolean> completion) {
    NEXT_ROUTE_EXECUTOR.execute(() -> {
      boolean reserved = false;
      boolean lockAcquired = RailController.tryAquireLock();
      try {
        if (lockAcquired && isRoutePreparationActive()) {
          reserved = validateAndReserveNextRoute(candidateRoute);
        } else if (!lockAcquired) {
          Logger.tag(TAG).debug("Dispatcher {} could not acquire route-reservation lock; it will brake", dispatcher.getName());
        }
      } catch (RuntimeException ex) {
        dispatcher.setNextRouteBean(null);
        Logger.tag(TAG).error("Dispatcher {} failed to reserve next route {}: {}",
                dispatcher.getName(), candidateRoute == null ? null : candidateRoute.getId(), ex.getMessage());
      } finally {
        if (lockAcquired) {
          RailController.releaseLock();
        }
      }

      completeAfterSwitchTime(candidateRoute, reserved, completion);
    });
  }

  private void completeAfterSwitchTime(RouteBean reservedRoute, boolean reserved, Consumer<Boolean> completion) {
    if (!reserved) {
      completion.accept(false);
      return;
    }

    Integer estimatedSwitchTime = getEstimatedSwitchTime(reservedRoute);
    int waitMillis = estimatedSwitchTime == null ? 0 : estimatedSwitchTime;
    if (waitMillis <= 500) {
      Logger.tag(TAG).debug("Dispatcher {} route {} is ready; estimated switch time {} ms is within the 500 ms allowance",
              dispatcher.getName(), reservedRoute.getId(), waitMillis);
      completion.accept(true);
      return;
    }

    // The command station acknowledgement only confirms that it received
    // the command. Keep route preparation pending for the configured switch
    // time so the turnout has time to move physically.
    Logger.tag(TAG).debug("Dispatcher {} route {} is reserved; waiting {} ms for the estimated switch time to elapse",
            dispatcher.getName(), reservedRoute.getId(), waitMillis);
    NEXT_ROUTE_TIMER.schedule(() -> {
      Logger.tag(TAG).debug("Dispatcher {} estimated switch time elapsed; route {} is ready",
              dispatcher.getName(), reservedRoute.getId());
      completion.accept(true);
    }, waitMillis, TimeUnit.MILLISECONDS);
  }

  boolean validateAndReserveNextRoute(RouteBean candidateRoute) {
    if (candidateRoute == null) {
      return false;
    }

    List<RouteBean> availableRoutes = PersistenceFactory.getService().getRoutes(candidateRoute.getFromTileId(), candidateRoute.getFromSuffix());
    RouteBean validatedRoute = null;

    for (RouteBean availableRoute : availableRoutes) {
      if (candidateRoute.getId().equals(availableRoute.getId())) {
        validatedRoute = availableRoute;
        break;
      }
    }

    if (validatedRoute == null) {
      Logger.tag(TAG).debug("Dispatcher {} candidate next route {} is no longer available", dispatcher.getName(), candidateRoute.getId());
      return false;
    }

    LocomotiveBean locomotive = dispatcher.getLocomotiveBean();

    boolean commuter = locomotive.isCommuter();
    int trainLenght;
    if (locomotive.getTrainLength() != null) {
      trainLenght = locomotive.getTrainLength();
    } else {
      trainLenght = 0;
    }

    if (!isNextRouteAvailable(validatedRoute, commuter, trainLenght)) {
      Logger.tag(TAG).debug("Dispatcher {} candidate next route {} failed final validation", dispatcher.getName(), validatedRoute.getId());
      return false;
    }

    // Only now does the candidate become the real next route.
    dispatcher.setNextRouteBean(validatedRoute);
    return reserveNextRoute();
  }

  boolean reserveNextRoute() {
    LocomotiveBean locomotive = dispatcher.getLocomotiveBean();
    RouteBean nextRoute = dispatcher.getNextRouteBean();

    if (nextRoute == null || !isRoutePreparationActive()) {
      dispatcher.setNextRouteBean(null);
      return false;
    }
    Logger.trace("Reserving next route {}", nextRoute);

    if (!nextRouteNotOverlapped(nextRoute)) {
      dispatcher.setNextRouteBean(null);
      Logger.trace("{} NOT Locked because it conflicts with another route", nextRoute);
      return false;
    }

    BlockBean nextDestinationBlock = dispatcher.getNextDestinationBlock();
    boolean routeLockSet = false;
    try {
      nextRoute.setLocked(true);
      //routeLockSet = true;
      PersistenceFactory.getService().persistRouteOnly(nextRoute);

      String nextDestinationTileId = nextRoute.getToTileId();
      String nextArrivalSuffix = nextRoute.getToSuffix();

      Logger.tag(TAG).debug("Next Destination: {} Arrival on the {} side of the block. Loco direction: {}",
              nextDestinationTileId, nextArrivalSuffix, locomotive.getDispatcherDirection());

      BlockBean departureBlock = dispatcher.getDestinationBlock();
      nextDestinationBlock.setBlockState(BlockBean.BlockState.LOCKED);
      nextDestinationBlock.setLocomotive(locomotive);
      nextDestinationBlock.setArrivalSuffix(nextArrivalSuffix);
      nextDestinationBlock.setLogicalDirection(departureBlock.getLogicalDirection());

      List<RouteElementBean> turnouts = getTurnouts(nextRoute);
      Logger.trace("There are {} turnouts in the next route.", turnouts.size());

      int turnoutCount = turnouts.size();
      int turnoutIdx = 0;
      for (RouteElementBean reb : turnouts) {
        if (!isRoutePreparationActive()) {
          rollbackNextRouteReservation(nextRoute);
          return false;
        }

        AccessoryBean.AccessoryValue av = reb.getAccessoryValue();
        AccessoryBean turnout = reb.getTileBean().getAccessoryBean();
        Logger.tag(TAG).debug("Setting Turnout {} [{}] to : {}", turnout.getName(), turnout.getAddress(), av.getValue());

        if (!switchAccessory(turnout, av, this::isRoutePreparationActive)) {
          Logger.tag(TAG).warn("Accessory {} with address {} timed out or route preparation was cancelled on switch command to {}; rejecting next route",
                  turnout.getName(), turnout.getAddress(), av.getValue());
          rollbackNextRouteReservation(nextRoute);
          return false;
        }

        turnoutIdx++;
        if (turnoutCount > turnoutIdx) {
          pause(100);
        }
      }
      Logger.trace("Dispatcher {} turnouts set for next route {}", dispatcher.getName(), nextRoute.getId());

      PersistenceFactory.getService().persist(nextDestinationBlock);
      showRoute(nextRoute, Color.yellow);
      Logger.tag(TAG).debug("Dispatcher {} next route {} is locked", dispatcher.getName(), nextRoute.getId());

      dispatcher.showBlockState(nextDestinationBlock);
      return true;
    } catch (RuntimeException ex) {
      if (routeLockSet) {
        rollbackNextRouteReservation(nextRoute);
      } else {
        dispatcher.setNextRouteBean(null);
      }
      throw ex;
    }
  }

  private boolean isRoutePreparationActive() {
    StateMachine stateMachine = dispatcher.getStateMachine();
    return dispatcher.getRailController().isAutoModeActive()
            && stateMachine != null
            && !stateMachine.isRequestStop()
            && !stateMachine.isSuspendedForConnectionLoss();
  }

  private void rollbackNextRouteReservation(RouteBean nextRoute) {
    if (nextRoute == null) {
      dispatcher.setNextRouteBean(null);
      return;
    }

    BlockBean nextDestinationBlock = PersistenceFactory.getService().getBlockByTileId(nextRoute.getToTileId());
    if (nextDestinationBlock != null
            && dispatcher.getLocomotiveId().equals(nextDestinationBlock.getLocomotiveId())) {
      nextDestinationBlock.setBlockState(BlockBean.BlockState.FREE);
      nextDestinationBlock.setArrivalSuffix(null);
      nextDestinationBlock.setLocomotive(null);
      PersistenceFactory.getService().persist(nextDestinationBlock);
      dispatcher.showBlockState(nextDestinationBlock);
    }

    nextRoute.setLocked(false);
    PersistenceFactory.getService().persistRouteOnly(nextRoute);
    dispatcher.resetRoute(nextRoute);
    dispatcher.setNextRouteBean(null);
    Logger.tag(TAG).debug("Dispatcher {} rolled back unconfirmed next route {}", dispatcher.getName(), nextRoute.getId());
  }

  void pause(int millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  boolean switchAccessory(AccessoryBean accessory, AccessoryBean.AccessoryValue value) {
    return switchAccessory(accessory, value, () -> true);
  }

  private boolean switchAccessory(AccessoryBean accessory, AccessoryBean.AccessoryValue value, BooleanSupplier continueWaiting) {

    AccessoryListener al = new AccessoryListener(accessory, value, this);
    try {
      switched = false;
      JCS.getJcsCommandStation().addAccessoryEventListener(accessory.getId(), al);

      long started = System.nanoTime();
      long timemax = started + TimeUnit.SECONDS.toNanos(5);

      Logger.trace("Accessory: {} Address: {} Protocol: {} Switchtime: {}", accessory.getId(), accessory.getAddress(), accessory.getProtocol(), accessory.getSwitchTime());

      JCS.getJcsCommandStation().switchAccessory(accessory, value);
      Logger.trace("Switched Accessory {} to: {} Waiting for command confirmation...", accessory.getId(), value);

      while (!switched && System.nanoTime() < timemax) {
        if (Thread.currentThread().isInterrupted() || !continueWaiting.getAsBoolean()) {
          return false;
        }
        pause(10);
      }

      long elapsedMs = TimeUnit.NANOSECONDS.toMillis(
              System.nanoTime() - started
      );

      if (!switched) {
        Logger.tag(TAG).warn(
                "Dispatcher {} timeout waiting for accessory {} to report {}",
                dispatcher.getName(),
                accessory.getId(),
                value
        );
      } else {
        Logger.tag(TAG).debug("Dispatcher " + dispatcher.getName() + " has switched accessory " + accessory.getId() + " to " + value + " in " + elapsedMs + " ms.");
      }

      return switched;
    } catch (Exception e) {
      Logger.tag(TAG).error("Dispatcher " + dispatcher.getName() + " Error switching accessory " + accessory.getId() + " to " + value + " Cause: " + e.getMessage());
    } finally {
      JCS.getJcsCommandStation().removeAccessoryEventListener(accessory.getId(), al);
    }
    return false;
  }

  void waitForAccessory(boolean switched) {
    this.switched = switched;
  }

  private boolean isAllowed(boolean allowCommuter, boolean allowNonCommuter, boolean commuter) {
    //both flags are the same → all trains allowedBlock
    if (allowCommuter == allowNonCommuter) {
      return true;
    }

    // only non-commuter allowedBlock
    if (!allowCommuter && allowNonCommuter) {
      return !commuter;
    }

    // only commuter allowedBlock
    if (allowCommuter && !allowNonCommuter) {
      return commuter;
    }

    // Should never happen, but default deny
    return false;
  }

  private boolean routeNotOverlapped(RouteBean route) {
    boolean conflict = PersistenceFactory.getService().hasRouteConflict(route.getId());
    Logger.trace("Candidate Route {} conflicts with an other route: {}", route.getId(), conflict);
    return !conflict;
  }

  private boolean nextRouteNotOverlapped(RouteBean route) {
    boolean conflict = PersistenceFactory.getService().hasNextRouteConflict(route.getId());
    Logger.trace("Candidate Next Route {} conflicts with an other route: {}", route.getId(), conflict);
    return !conflict;
  }

  private List<RouteElementBean> getTurnouts(RouteBean routeBean) {
    List<RouteElementBean> rel = routeBean.getRouteElements();
    List<RouteElementBean> turnouts = new ArrayList<>();
    for (RouteElementBean reb : rel) {
      if (reb.isTurnout()) {
        turnouts.add(reb);
      }
    }
    return turnouts;
  }

  void showRoute(RouteBean routeBean, Color routeColor) {
    Logger.tag(TAG).trace("Show route " + routeBean.toLogString());
    List<RouteElementBean> routeElements = routeBean.getRouteElements();

    for (RouteElementBean re : routeElements) {
      String tileId = re.getTileId();
      Tile tile = TileCache.findTile(tileId);
      if (tile != null) {
        TileBean.Orientation incomingSide = re.getIncomingOrientation();

        tile.setIncomingSide(incomingSide);
        tile.setTrackRouteColor(Tile.DEFAULT_ROUTE_TRACK_COLOR);

        if (re.isTurnout()) {
          AccessoryBean.AccessoryValue routeState = re.getAccessoryValue();
          tile.setRouteValue(routeState);
        } else if (re.isBlock()) {
          if (re.getTileId().equals(routeBean.getFromTileId())) {
            //departure block
            tile.setBlockState(BlockBean.BlockState.OUTBOUND);
          } else {
            tile.setBlockState(BlockBean.BlockState.INBOUND);
          }
        }
        tile.setShowRoute(true);
      } else {
        Logger.tag(TAG).warn("Tile with id " + tileId + " NOT in TileCache!");
      }
    }
  }

  private class AccessoryListener implements AccessoryEventListener {

    private final AccessoryBean accessoryBean;
    private final RouteManager routeManager;
    private final AccessoryBean.AccessoryValue value;

    AccessoryListener(AccessoryBean accessoryBean, AccessoryBean.AccessoryValue value, RouteManager callback) {
      this.accessoryBean = accessoryBean;
      this.routeManager = callback;
      this.value = value;
    }

    @Override
    public void onAccessoryChange(AccessoryEvent accessoryEvent) {
      if (accessoryEvent.isEventFor(accessoryBean) && value == accessoryEvent.getValue()) {
        routeManager.waitForAccessory(true);
      }
    }
  }

}
