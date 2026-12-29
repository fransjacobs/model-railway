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
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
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
import jcs.entities.SensorBean;
import jcs.entities.TileBean;
import jcs.persistence.PersistenceFactory;
import jcs.persistence.PersistenceService;
import jcs.ui.layout.tiles.Block;
import jcs.ui.layout.tiles.Tile;
import jcs.ui.layout.tiles.TileCache;
import org.tinylog.Logger;

/**
 * RouteManager is in charge of finding and reserving a route (Driveway).
 */
class RouteManager {

  private volatile boolean switched;
  private final Dispatcher dispatcher;
  private volatile boolean swapLocomotiveDirection;
  private volatile Direction logicalDirection;
  private volatile RouteBean route;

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

  RouteManager(Dispatcher dispatcher) {
    this.dispatcher = dispatcher;
  }

  void searchAndReserveRouteAsync(Consumer<Reservation> completion) {
    reserveAsync(() -> searchRoute() ? route : null, false, completion);
  }

  private void reserveAsync(Supplier<RouteBean> findRoute, boolean next, Consumer<Reservation> completion) {
    StateMachine machine = dispatcher.getStateMachine();
    AbstractState state = machine == null ? null : machine.getCurrentState();
    BooleanSupplier active = () -> machine != null
            && dispatcher.getStateMachine() == machine
            && machine.getCurrentState() == state
            && dispatcher.getRailController().isAutoModeActive()
            && !machine.isRequestStop()
            && !machine.isSuspendedForConnectionLoss();

    NEXT_ROUTE_EXECUTOR.execute(() -> {
      Reservation reservation = null;
      int waitMillis = 0;
      boolean lockAcquired = RailController.tryAquireLock();
      try {
        if (lockAcquired && active.getAsBoolean()) {
          RouteBean candidate = findRoute.get();
          if (candidate != null) {
            Integer estimate = getEstimatedSwitchTime(candidate);
            waitMillis = estimate == null ? 0 : estimate;
            Direction reversal = !next && swapLocomotiveDirection ? LocomotiveBean.toggle(logicalDirection) : null;
            reservation = reserveRoute(candidate, next, reversal, active, PersistenceFactory.getService());
          }
        } else if (!lockAcquired) {
          Logger.tag(TAG).debug("Dispatcher {} could not acquire route-reservation lock", dispatcher.getName());
        }
      } catch (RuntimeException ex) {
        Logger.tag(TAG).error(ex, "Dispatcher {} failed to prepare a route", dispatcher.getName());
      } finally {
        if (lockAcquired) {
          RailController.releaseLock();
        }
      }

      completeAfterSwitchTime(reservation, waitMillis, completion);
    });
  }

  boolean searchRoute() {
    Logger.trace("Searching a free route for {} ...", dispatcher.getName());
    swapLocomotiveDirection = false;
    route = null;
    LocomotiveBean locomotive = dispatcher.getLocomotiveBean();
    boolean commuter = locomotive.isCommuter();

    String departureBlockId = dispatcher.getDepartureBlockId();
    BlockBean departureBlock = PersistenceFactory.getService().getBlock(departureBlockId);
    if (!hasKnownFeedback(departureBlock, departureBlockId)) {
      return false;
    }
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

    Logger.tag(TAG).debug("Dispatcher {} Choose Route {}{}",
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
      if (!hasRequiredSensors(destinationBlock, destinationTileId)) {
        continue;
      }

      int blockLenght;
      if (destinationBlock.getBlockLength() != null) {
        blockLenght = destinationBlock.getBlockLength();
      } else {
        blockLenght = 0;
      }

      boolean feedbackClear = isDestinationFeedbackClear(destinationBlock);
      boolean allowedBlock = isAllowed(destinationBlock.isAllowCommuterOnly(), destinationBlock.isAllowNonCommuterOnly(), commuter);
      boolean allowedRoute = isAllowed(possibleRoute.isAllowCommuterOnly(), possibleRoute.isAllowNonCommuterOnly(), commuter);

      Logger.tag(TAG).debug("Destination {} Commuter: {} Permission- Block: {} Route: {} feedback clear: {} length: {} TrainLength {}",
              destinationBlock.getId(),
              commuter,
              allowedBlock,
              allowedRoute,
              feedbackClear,
              blockLenght,
              trainLenght);

      boolean trainFitInBlock;
      if (trainLenght > 0 && blockLenght > 0) {
        trainFitInBlock = trainLenght <= blockLenght;
      } else {
        trainFitInBlock = true;
      }

      if (feedbackClear && allowedBlock && allowedRoute && trainFitInBlock && routeNotOverlapped(possibleRoute)) {
        checkedRoutes.add(possibleRoute);
        Logger.tag(TAG).debug("Dispatcher {} Route {} added as candidate.", this.dispatcher.getName(), possibleRoute.getId());
      }
    }

    return checkedRoutes;
  }

  Reservation reserveRoute(RouteBean candidate, boolean next, Direction reversal,
          BooleanSupplier active, PersistenceService persistence) {
    if (!canPrepare(active) || candidate.isLocked()
            || !routeFeedbackIsKnown(candidate, persistence)
            || !isDestinationFeedbackClear(persistence.getBlockByTileId(candidate.getToTileId()))
            || (next ? persistence.hasNextRouteConflict(candidate.getId()) : persistence.hasRouteConflict(candidate.getId()))) {
      return null;
    }

    Reservation reservation = new Reservation(candidate, next, reversal, active, persistence);
    // Keep overlapping routes out while turnouts are being set. The destination
    // and departure block are only written when the state machine accepts the route.
    candidate.setLocked(true);
    boolean prepared = false;
    try {
      persistence.persistRouteOnly(candidate);
      List<RouteElementBean> turnouts = getTurnouts(candidate);
      for (int i = 0; i < turnouts.size(); i++) {
        if (!canPrepare(active)) {
          return null;
        }
        RouteElementBean element = turnouts.get(i);
        AccessoryBean turnout = element.getTileBean().getAccessoryBean();
        AccessoryBean.AccessoryValue value = element.getAccessoryValue();
        if (turnout == null || value == null || !switchAccessory(turnout, value, active)) {
          Logger.tag(TAG).warn("Dispatcher {} rejected route {}: turnout {} could not be confirmed",
                  dispatcher.getName(), candidate.getId(), element.getTileId());
          return null;
        }

        // Preserve the existing command pacing for departures and through routes.
        if (!next || i + 1 < turnouts.size()) {
          pause(next ? 100 : 150);
        }
      }
      prepared = canPrepare(active);
      return prepared ? reservation : null;
    } finally {
      if (!prepared) {
        reservation.cancel();
      }
    }
  }

  private static boolean canPrepare(BooleanSupplier active) {
    return !Thread.currentThread().isInterrupted() && active.getAsBoolean();
  }

  Integer getEstimatedSwitchTime(RouteBean route) {
    Integer ast = PersistenceFactory.getService().getAverageAccessorySwitchTime(route);
    Logger.trace("Estimated Switchtime for route {}: {}", route.getId(), ast);
    return ast;
  }

  boolean routeFeedbackIsKnown(RouteBean candidate, PersistenceService persistence) {
    String fromTileId = candidate.getFromTileId();
    String toTileId = candidate.getToTileId();
    return hasKnownFeedback(persistence.getBlockByTileId(fromTileId), fromTileId)
            && hasKnownFeedback(persistence.getBlockByTileId(toTileId), toTileId);
  }

  private boolean hasRequiredSensors(BlockBean block, String blockRef) {
    if (block != null) {
      SensorBean plus = block.getPlusSensorBean();
      SensorBean min = block.getMinSensorBean();
      Integer plusId = block.getPlusSensorId();
      Integer minId = block.getMinSensorId();
      if (plusId != null && minId != null && !plusId.equals(minId)
              && plus != null && plusId.equals(plus.getId())
              && min != null && minId.equals(min.getId())) {
        return true;
      }
    }
    Logger.tag(TAG).debug("Dispatcher {} skipped block {}: automatic routing requires two distinct linked sensors (+ and -)",
            dispatcher.getName(), blockRef);
    return false;
  }

  boolean hasKnownFeedback(BlockBean block, String blockRef) {
    SensorMonitor monitor = dispatcher.getSensorMonitor();
    return hasRequiredSensors(block, blockRef) && monitor != null
            && monitor.isFeedbackKnown(block.getPlusSensorId(), block.getMinSensorId());
  }

  private boolean isDestinationFeedbackClear(BlockBean destination) {
    SensorMonitor monitor = dispatcher.getSensorMonitor();
    return destination != null && monitor != null
            && monitor.isFeedbackClear(destination.getPlusSensorId(), destination.getMinSensorId());
  }

  private boolean isNextRouteAvailable(RouteBean route, boolean commuter, int trainLenght) {
    BlockBean destination = PersistenceFactory.getService().getBlockByTileId(route.getToTileId());
    if (!hasRequiredSensors(destination, route.getToTileId()) || !isDestinationFeedbackClear(destination)) {
      return false;
    }
    int blockLenght;
    if (destination.getBlockLength() != null) {
      blockLenght = destination.getBlockLength();
    } else {
      blockLenght = 0;
    }

    boolean allowedBlock = isAllowed(destination.isAllowCommuterOnly(), destination.isAllowNonCommuterOnly(), commuter);
    boolean allowedRoute = isAllowed(route.isAllowCommuterOnly(), route.isAllowNonCommuterOnly(), commuter);

    boolean trainFitInBlock;
    if (trainLenght > 0 && blockLenght > 0) {
      trainFitInBlock = trainLenght <= blockLenght;
    } else {
      trainFitInBlock = true;
    }

    return allowedBlock && allowedRoute && trainFitInBlock && nextRouteNotOverlapped(route);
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
    if (!hasKnownFeedback(departureBlock, departureBlock == null ? "current destination" : departureBlock.getId())) {
      return null;
    }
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

  void validateAndReserveNextRouteAsync(RouteBean candidateRoute, Consumer<Reservation> completion) {
    reserveAsync(() -> validateNextRoute(candidateRoute), true, completion);
  }

  private void completeAfterSwitchTime(Reservation reservation, int waitMillis, Consumer<Reservation> completion) {
    if (reservation == null) {
      completion.accept(null);
      return;
    }

    Runnable ready = () -> {
      if (canPrepare(reservation.active)) {
        completion.accept(reservation);
      } else {
        reservation.cancel();
        completion.accept(null);
      }
    };

    // An acknowledgement confirms receipt. Keep the existing allowance for turnout travel.
    if (waitMillis > 500) {
      NEXT_ROUTE_TIMER.schedule(ready, waitMillis, TimeUnit.MILLISECONDS);
    } else {
      ready.run();
    }
  }

  private RouteBean validateNextRoute(RouteBean candidateRoute) {
    if (candidateRoute == null) {
      return null;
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
      return null;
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
      return null;
    }

    return validatedRoute;
  }

  /**
   * Owns a route lock until the preparing state accepts it or cancels it. In either case the state consumes the reservation exactly once.
   */
  final class Reservation {

    private final RouteBean reservedRoute;
    private final boolean next;
    private final Direction reversal;
    private final BooleanSupplier active;
    private final PersistenceService persistence;
    private boolean finished;

    private Reservation(RouteBean reservedRoute, boolean next, Direction reversal,
            BooleanSupplier active, PersistenceService persistence) {
      this.reservedRoute = reservedRoute;
      this.next = next;
      this.reversal = reversal;
      this.active = active;
      this.persistence = persistence;
    }

    synchronized boolean accept() {
      if (finished) {
        return false;
      }

      try {
        if (!canPrepare(active)) {
          return false;
        }
        if (reversal != null) {
          if (!routeFeedbackIsKnown(reservedRoute, persistence)) {
            return false;
          }
          dispatcher.changeLocomotiveDirection(reversal);
          pause(250);
        }

        // The timer does not own the original semaphore. Serialize the final
        // occupancy check and block writes with other persistence changes.
        synchronized (persistence) {
          if (!canPrepare(active) || !assignBlocks()) {
            return false;
          }
        }
        finished = true;
        return true;
      } catch (RuntimeException ex) {
        Logger.tag(TAG).error(ex, "Dispatcher {} could not complete reservation of route {}",
                dispatcher.getName(), reservedRoute.getId());
        return false;
      } finally {
        if (!finished) {
          cancel();
        }
      }
    }

    private boolean assignBlocks() {
      BlockBean destination = persistence.getBlockByTileId(reservedRoute.getToTileId());
      BlockBean departure = persistence.getBlockByTileId(reservedRoute.getFromTileId());
      LocomotiveBean locomotive = dispatcher.getLocomotiveBean();
      if (locomotive == null
              || !hasKnownFeedback(departure, reservedRoute.getFromTileId())
              || !hasRequiredSensors(destination, reservedRoute.getToTileId())
              || !Objects.equals(locomotive.getId(), departure.getLocomotiveId())
              || destination.getBlockState() != BlockBean.BlockState.FREE
              || destination.getLocomotiveId() != null
              || !isDestinationFeedbackClear(destination)) {
        return false;
      }

      BlockSnapshot previousDestination = new BlockSnapshot(destination);
      BlockSnapshot previousDeparture = new BlockSnapshot(departure);
      boolean departureWriteStarted = false;
      boolean committed = false;
      try {
        destination.setBlockState(BlockBean.BlockState.LOCKED);
        destination.setLocomotive(locomotive);
        destination.setArrivalSuffix(reservedRoute.getToSuffix());
        destination.setLogicalDirection(next ? departure.getLogicalDirection() : locomotive.getDirection().getDirection());
        persistence.persist(destination);

        if (!next) {
          departureWriteStarted = true;
          departure.setBlockState(BlockBean.BlockState.OCCUPIED);
          departure.setDepartureSuffix(reservedRoute.getFromSuffix());
          persistence.persist(departure);
        }

        if (!canPrepare(active)) {
          return false;
        }

        if (next) {
          dispatcher.setNextRouteBean(reservedRoute);
        } else {
          setDepartureAndArrivalSensors(departure, destination, reservedRoute);
          dispatcher.setRouteBean(reservedRoute);
        }
        committed = true;
      } finally {
        if (!committed) {
          boolean destinationRestored = restoreBlock(destination, previousDestination);
          boolean departureRestored = !departureWriteStarted || restoreBlock(departure, previousDeparture);
          if (!destinationRestored || !departureRestored) {
            // Keep overlapping routes excluded if the database still holds a partial reservation.
            finished = true;
            Logger.tag(TAG).error("Route {} remains locked because its block reservation could not be restored",
                    reservedRoute.getId());
          }
        }
      }

      try {
        if (next) {
          showRoute(reservedRoute, Color.yellow);
        } else {
          dispatcher.showBlockState(departure);
        }
        dispatcher.showBlockState(destination);
        Logger.tag(TAG).debug("Dispatcher {} reserved route {} to block {}",
                dispatcher.getName(), reservedRoute.getId(), destination.getId());
      } catch (RuntimeException ex) {
        Logger.tag(TAG).error(ex, "Could not display the reservation of route {}", reservedRoute.getId());
      }
      return true;
    }

    private boolean restoreBlock(BlockBean block, BlockSnapshot previous) {
      try {
        BlockBean saved = persistence.getBlockByTileId(block.getTileId());
        if (saved != null && !previous.matches(saved)) {
          previous.restore(saved);
          persistence.persist(saved);
        }
        return true;
      } catch (RuntimeException ex) {
        Logger.tag(TAG).error(ex, "Could not restore block {} while cancelling route {}",
                block.getId(), reservedRoute.getId());
        return false;
      }
    }

    synchronized void cancel() {
      if (finished) {
        return;
      }

      finished = true;
      try {
        reservedRoute.setLocked(false);
        persistence.persistRouteOnly(reservedRoute);
        Logger.tag(TAG).debug("Dispatcher {} released unaccepted route {}", dispatcher.getName(), reservedRoute.getId());
      } catch (RuntimeException ex) {
        reservedRoute.setLocked(true);
        Logger.tag(TAG).error(ex, "Could not release route {}", reservedRoute.getId());
      }
    }
  }

  private record BlockSnapshot(String status, LocomotiveBean locomotive, Long locomotiveId,
          String arrivalSuffix, String logicalDirection) {

    BlockSnapshot(BlockBean block) {
      this(block.getStatus(), block.getLocomotive(), block.getLocomotiveId(),
              block.getArrivalSuffix(), block.getLogicalDirection());
    }

    boolean matches(BlockBean block) {
      return Objects.equals(status, block.getStatus())
              && Objects.equals(locomotiveId, block.getLocomotiveId())
              && Objects.equals(arrivalSuffix, block.getArrivalSuffix())
              && Objects.equals(logicalDirection, block.getLogicalDirection());
    }

    void restore(BlockBean block) {
      block.setStatus(status);
      block.setLocomotive(locomotive);
      block.setLocomotiveId(locomotiveId);
      block.setArrivalSuffix(arrivalSuffix);
      block.setLogicalDirection(logicalDirection);
    }
  }

  private void setDepartureAndArrivalSensors(BlockBean departure, BlockBean destination, RouteBean reservedRoute) {
    boolean departPlus = "+".equals(reservedRoute.getFromSuffix());
    dispatcher.setOccupationSensorId(departPlus ? departure.getMinSensorId() : departure.getPlusSensorId());
    dispatcher.setExitSensorId(departPlus ? departure.getPlusSensorId() : departure.getMinSensorId());

    boolean arrivePlus = "+".equals(reservedRoute.getToSuffix());
    dispatcher.setEnterSensorId(arrivePlus ? destination.getPlusSensorId() : destination.getMinSensorId());
    dispatcher.setInSensorId(arrivePlus ? destination.getMinSensorId() : destination.getPlusSensorId());
  }

  void pause(int millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  boolean switchAccessory(AccessoryBean accessory, AccessoryBean.AccessoryValue value, BooleanSupplier continueWaiting) {
    AccessoryListener al = new AccessoryListener(accessory, value, this);
    try {
      switched = false;
      JCS.getJcsCommandStation().addAccessoryEventListener(accessory.getId(), al);

      long started = System.nanoTime();
      //TODO: configurable timeout
      long timemax = started + TimeUnit.SECONDS.toNanos(5);

      Logger.tag(TAG).debug("Accessory: {} Address: {} Protocol: {} Switchtime: {}", accessory.getId(), accessory.getAddress(), accessory.getProtocol(), accessory.getSwitchTime());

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
