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
import java.util.Date;
import static jcs.commandStation.automation.AbstractState.State.ARRIVED;
import static jcs.commandStation.automation.RailController.TAG;
import jcs.entities.BlockBean;
import jcs.entities.LocomotiveBean;
import jcs.entities.RouteBean;
import jcs.entities.StationBean;
import jcs.entities.StationBlockBean;
import jcs.persistence.PersistenceFactory;
import org.tinylog.Logger;

/**
 * Arrive or InBlock State. The state when a train has arrived in the destination block.<br>
 */
class ArrivedState extends AbstractState {

  boolean alwaysStop = true;
  private final boolean passingThrough;

  ArrivedState() {
    this(false);
  }

  ArrivedState(boolean passingThrough) {
    super(ARRIVED);
    this.passingThrough = passingThrough;
  }

  /**
   * Handle the arrival. Free the departure block. Occupy the destination block. Reset the Route.<br>
   * When the Locomotive has to stop send the stop command to the Command Station.<br>
   *
   * @param dispatcher
   */
  @Override
  void onEnter(Dispatcher dispatcher) {
    super.onEnter(dispatcher);

    BlockBean destinationBlock = dispatcher.getDestinationBlock();
    alwaysStop = destinationBlock.isAlwaysStop();

    Logger.tag(TAG).debug("Dispatcher {} has arrived in Destination block: {} and {} ...",
            dispatcher.getName(), destinationBlock.getDescription(), (alwaysStop ? "must stop" : "may continue"));

    if (alwaysStop || dispatcher.getNextRouteBean() == null) {
      //Stop the locomotive
      dispatcher.changeLocomotiveVelocity(0);
      Logger.trace((dispatcher.getNextRouteBean() == null ? "Next route not yet available " : "") + "Locomotive " + dispatcher.getName() + " is stopped...");
    }
  }

  @Override
  AbstractState execute() {
    boolean nextRoutePrepared = false;

    BlockBean departureBlock = dispatcher.getDepartureBlock();
    BlockBean destinationBlock = dispatcher.getDestinationBlock();

    //Unsubscribe departure sensors
    dispatcher.getSensorMonitor().unsubscribe(dispatcher.getOccupationSensorId(), null);
    dispatcher.getSensorMonitor().unsubscribe(dispatcher.getExitSensorId(), null);
    dispatcher.setOccupationSensorId(null);
    dispatcher.setExitSensorId(null);

    Logger.tag(TAG).trace("Clearing departureBlock " + departureBlock.getId());
    departureBlock.setBlockState(BlockBean.BlockState.FREE);
    departureBlock.setLocomotive(null);
    departureBlock.setArrivalSuffix(null);
    departureBlock.setLogicalDirection(null);
    PersistenceFactory.getService().persist(departureBlock);

    destinationBlock.setBlockState(BlockBean.BlockState.OCCUPIED);
    LocomotiveBean locomotive = dispatcher.getLocomotiveBean();
    destinationBlock.setLocomotive(locomotive);
    destinationBlock.setLogicalDirection(locomotive.getDirection().getDirection());
    destinationBlock.setArrivalSuffix(dispatcher.getRouteBean().getToSuffix());
    PersistenceFactory.getService().persist(destinationBlock);

    dispatcher.showBlockState(departureBlock);
    dispatcher.showBlockState(destinationBlock);

    Logger.trace("Arrived in: " + destinationBlock.getId());

    //Is the block where we just arrived part of a station?
    StationBean station = dispatcher.getStation(destinationBlock);
    if (station != null) {
      //Set the arrival time
      StationBlockBean sbb = station.getStationBlockBean(destinationBlock);
      sbb.setLastUpdated(new Date());
      PersistenceFactory.getService().persist(station);
    }

    //Now Clear the route as we have arrived
    RouteBean route = dispatcher.getRouteBean();
    Logger.trace("resetting old route " + route.getId());
    route.setLocked(false);
    PersistenceFactory.getService().persist(route);
    dispatcher.resetRoute(route);
    dispatcher.setRouteBean(null);

    boolean stopAfterCurrentRoute = alwaysStop
            || !dispatcher.getRailController().isAutoModeActive()
            || dispatcher.getStateMachine().isRequestStop()
            || !dispatcher.isLocomotiveStarted();
    if (stopAfterCurrentRoute && dispatcher.getNextRouteBean() != null) {
      releaseNextRoute();
    }

    if (!stopAfterCurrentRoute && dispatcher.getNextRouteBean() != null
            && dispatcher.getNextRouteBean().isLocked()) {

      Logger.tag(TAG).debug("Dispatcher {} is continuing with route: {}",
              dispatcher.getName(), dispatcher.getNextRouteBean().getId());

      //Now setup the next route
      route = dispatcher.getNextRouteBean();
      dispatcher.setRouteBean(route);
      // New Departure and destination block should be set...
      departureBlock = dispatcher.getDepartureBlock();
      destinationBlock = dispatcher.getDestinationBlock();

      Logger.tag(TAG).debug("Dispatcher {} New departure: {} New destination: {} ...",
              dispatcher.getName(), departureBlock.getId(), destinationBlock.getId());

      String arrivalSuffix = route.getToSuffix();
      String departureSuffix = route.getFromSuffix();

      //Now that we have set the next route lets determine which sensors are playing a role.
      //On the departure side we have the OccupiedSensor, ie the IN sensor when arriving.
      //The exit sensor i.e the last sensor to leave the departure block.
      Integer occupancySensorId, exitSensorId;
      if ("+".equals(departureSuffix)) {
        occupancySensorId = departureBlock.getMinSensorId();
        exitSensorId = departureBlock.getPlusSensorId();
      } else {
        occupancySensorId = departureBlock.getPlusSensorId();
        exitSensorId = departureBlock.getMinSensorId();
      }
      dispatcher.setOccupationSensorId(occupancySensorId);
      dispatcher.setExitSensorId(exitSensorId);

      //On the destination side we have the enterSensor end the IN sensor.
      //From which side on the block is the train expected to arrive?
      Integer enterSensorId, inSensorId;
      if ("+".equals(arrivalSuffix)) {
        enterSensorId = destinationBlock.getPlusSensorId();
        inSensorId = destinationBlock.getMinSensorId();
      } else {
        enterSensorId = destinationBlock.getMinSensorId();
        inSensorId = destinationBlock.getPlusSensorId();
      }

      dispatcher.setEnterSensorId(enterSensorId);
      dispatcher.setInSensorId(inSensorId);

      Logger.tag(TAG).debug("Dispatcher " + dispatcher.getName() + " Departure: " + departureBlock.getId() + " Occupancy Sensor: " + occupancySensorId + " Exit Sensor: " + exitSensorId);
      Logger.tag(TAG).debug("Dispatcher " + dispatcher.getName() + " Destination: " + destinationBlock.getId() + " Enter Sensor: " + enterSensorId + " In Sensor: " + inSensorId);

      PersistenceFactory.getService().persist(departureBlock);
      PersistenceFactory.getService().persist(destinationBlock);

      dispatcher.showBlockState(departureBlock);
      dispatcher.showBlockState(destinationBlock);

      dispatcher.getRouteManager().showRoute(route, Color.green);

      //Clear the next routes
      dispatcher.setNextRouteBean(null);
      nextRoutePrepared = true;
    }

    //refresh
    locomotive = dispatcher.getLocomotiveBean();
    Logger.tag(TAG).debug("Dispatcher " + dispatcher.getName() + " Arrived in " + destinationBlock.getDescription() + " next Route " + (nextRoutePrepared ? "is" : "is not") + " prepared. Direction: " + locomotive.getDirection() + (dispatcher.getRouteBean() != null ? " Route: " + dispatcher.getRouteBean().getId() : "") + " Velocity: " + locomotive.getVelocity() + "...");

    if (stopAfterCurrentRoute || !nextRoutePrepared) {
      return new WaitingState();
    } else {
      if (passingThrough) {
        return new DepartingState(true);
      }
      return new DepartingState();
    }
  }

  private void releaseNextRoute() {
    RouteBean nextRoute = dispatcher.getNextRouteBean();
    if (nextRoute == null) {
      return;
    }

    BlockBean nextDestination = dispatcher.getNextDestinationBlock();
    if (nextDestination != null && java.util.Objects.equals(dispatcher.getLocomotiveId(), nextDestination.getLocomotiveId())) {
      nextDestination.setLocomotive(null);
      nextDestination.setBlockState(BlockBean.BlockState.FREE);
      nextDestination.setArrivalSuffix(null);
      nextDestination.setLogicalDirection(null);
      PersistenceFactory.getService().persist(nextDestination);
      dispatcher.showBlockState(nextDestination);
    }

    nextRoute.setLocked(false);
    PersistenceFactory.getService().persist(nextRoute);
    dispatcher.resetRoute(nextRoute);
    dispatcher.setNextRouteBean(null);

    Logger.tag(TAG).debug("Dispatcher {} released reserved next route {} because it must stop after the current block",
            dispatcher.getName(), nextRoute.getId());
  }

  @Override
  void onExit() {

  }

  @Override
  boolean canStopLocomotive() {
    return false;
  }

}
