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
import java.util.concurrent.CompletableFuture;
import static jcs.commandStation.automation.AbstractState.State.PREPNEXTROUTE;
import static jcs.commandStation.automation.RailController.TAG;
import jcs.commandStation.events.SensorEvent;
import jcs.entities.BlockBean;
import jcs.entities.LocomotiveBean;
import jcs.entities.RouteBean;
import jcs.persistence.PersistenceFactory;
import org.tinylog.Logger;

/**
 * Prepare next Route when possible to continue driving.<br>
 * I could be the case the the in sensor is triggered while searching for a route.<br>
 * To avoid a ghost subscribe to the in sensor event
 */
class PrepareNextRouteState extends AbstractState implements SensorEventCallback {

  private final CompletableFuture<RouteManager.Reservation> reservationResult = new CompletableFuture<>();
  private volatile Integer inSensorId;
  private volatile boolean nextRouteFound;
  private volatile boolean inSensorTriggered = false;
  private boolean reservationStarted;
  private boolean speedReduced;
  private int speedBeforeRoutePreparation;
  private RouteBean candidateRoute;

  PrepareNextRouteState() {
    super(PREPNEXTROUTE);
  }

  @Override
  void onEnter(Dispatcher dispatcher) {
    super.onEnter(dispatcher);

    LocomotiveBean locomotive = dispatcher.getLocomotiveBean();

    if (locomotive.getVelocity() != null) {
      speedBeforeRoutePreparation = locomotive.getVelocity();
    } else {
      speedBeforeRoutePreparation = 0;
    }

    // Subscribe before route search so the IN sensor can stop a train that
    // reaches the block while the next route is being prepared.
    inSensorId = dispatcher.getInSensorId();
    dispatcher.getSensorMonitor().subscribe(inSensorId, this);

    if (dispatcher.getSensorMonitor().isSensorActive(inSensorId)) {
      inSensorTriggered = true;
      dispatcher.changeLocomotiveVelocity(0);
      Logger.tag(TAG).debug("Dispatcher {} IN sensor {} was already active when entering PrepareNextRouteState", dispatcher.getName(), inSensorId);
    }

    BlockBean departureBlock = dispatcher.getDepartureBlock();
    BlockBean destinationBlock = dispatcher.getDestinationBlock();
    RouteBean route = dispatcher.getRouteBean();

    Logger.tag(TAG).trace("Destination block " + destinationBlock.getId() + " In SensorId: " + inSensorId);

    departureBlock.setBlockState(BlockBean.BlockState.OUTBOUND);
    destinationBlock.setBlockState(BlockBean.BlockState.INBOUND);

    PersistenceFactory.getService().persist(departureBlock);
    PersistenceFactory.getService().persist(destinationBlock);

    dispatcher.showBlockState(departureBlock);
    dispatcher.getRouteManager().showRoute(route, Color.magenta);
    dispatcher.showBlockState(destinationBlock);

    if (!dispatcher.getStateMachine().isRequestStop() && dispatcher.getRailController().isAutoModeActive()) {
      candidateRoute = dispatcher.getRouteManager().findNextRoute();
    }
    nextRouteFound = candidateRoute != null;
    if (!nextRouteFound) {
      // There is no candidate to reserve. Continue into braking immediately.
      reservationResult.complete(null);
      return;
    }

    int estimatedSwitchTime = dispatcher.getRouteManager().getEstimatedSwitchTime(candidateRoute);

    //TODO: configurabe time vai properties
    if (estimatedSwitchTime > 500 && !inSensorTriggered) {
      Integer speedTwo = locomotive.getSpeedTwo();
      if (speedTwo == null || speedTwo <= 0) {
        speedTwo = 30;
      }

      int reducedVelocity = Dispatcher.speedPercentageToVelocity(speedTwo);
      dispatcher.changeLocomotiveVelocity(reducedVelocity);
      speedReduced = true;
      Logger.tag(TAG).debug("Dispatcher {} reducing speed to {} while reserving next route; estimated switch time {} ms",
              dispatcher.getName(), reducedVelocity, estimatedSwitchTime);
    }
  }

  @Override
  AbstractState execute() {
    BlockBean destinationBlock = dispatcher.getDestinationBlock();

    if (nextRouteFound && !reservationStarted) {
      if (dispatcher.getStateMachine().isRequestStop() || !dispatcher.getRailController().isAutoModeActive()) {
        reservationResult.complete(null);
      } else {
        reservationStarted = true;
        dispatcher.getRouteManager().validateAndReserveNextRouteAsync(candidateRoute, reservation -> {
          reservationResult.complete(reservation);
          dispatcher.wakeup();
        });

        Logger.tag(TAG).debug("Dispatcher {} is preparing next route {} asynchronously; current speed {}",
                dispatcher.getName(), candidateRoute.getId(), dispatcher.getLocomotiveBean().getVelocity());

        return this;
      }
    }

    if (!reservationResult.isDone()) {
      return this;
    }

    RouteManager.Reservation reservation = reservationResult.getNow(null);
    boolean nextRouteAvailable = reservation != null && reservation.accept();

    dispatcher.handleSignal(state);

    if (nextRouteAvailable && speedBeforeRoutePreparation > 0 && (speedReduced || inSensorTriggered)) {
      dispatcher.changeLocomotiveVelocity(speedBeforeRoutePreparation);

      Logger.tag(TAG).debug("Dispatcher {} restored speed to {} after next route reservation",
              dispatcher.getName(), speedBeforeRoutePreparation);
    }

    Logger.tag(TAG).debug("Dispatcher {} in {}: next route {}. Current speed {}. IN sensor {} triggered: {}",
            dispatcher.getName(), destinationBlock.getDescription(),
            nextRouteAvailable ? "reserved" : "not reserved",
            dispatcher.getLocomotiveBean().getVelocity(), inSensorId, inSensorTriggered);

    if (inSensorTriggered) {
      // A successful reservation permits the train to continue through this
      // block at its saved speed. A failed reservation arrives stopped and waits.
      return new ArrivedState(nextRouteAvailable);
    }

    if (nextRouteAvailable) {
      return new PassingThroughState(false);
    }
    return new BrakingState(false);
  }

  @Override
  void onExit() {
    reservationResult.thenAccept(reservation -> {
      if (reservation != null) {
        reservation.cancel();
      }
    });
    dispatcher.getSensorMonitor().unsubscribe(inSensorId, this);
  }

  @Override
  boolean canStopLocomotive() {
    return false;
  }

  @Override
  public void onEvent(SensorEvent event) {
    if (inSensorId.equals(event.getSensorId())) {
      if (!inSensorTriggered) {
        if (event.isActive()) {
          inSensorTriggered = true;
          //Stop the locomotive!
          dispatcher.changeLocomotiveVelocity(0);

          Logger.tag(TAG).debug("Dispatcher {} Occupied (in) event during next route preparation! Sensor {} Value {}",
                   dispatcher.getName(), event.getSensorId(), (event.isActive() ? "On" : "Off"));
        }
      }
    } else {
      Logger.trace("Event for {} not for this state...", event.getSensorId());
    }
  }
}
