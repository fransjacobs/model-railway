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

import static jcs.commandStation.automation.AbstractState.State.DEPARTING;
import static jcs.commandStation.automation.RailController.TAG;
import jcs.entities.BlockBean;
import jcs.entities.LocomotiveBean;
import jcs.persistence.PersistenceFactory;
import org.tinylog.Logger;

/**
 * Departing state of the Auto Drive State machine.<br>
 * This state is entered when a valid route is found and reserved.<br>
 * This state will start the locomotive by sending the direction and start velocity commands to the command station.<br>
 * Then it will automatically transition to the running state
 */
class DepartingState extends AbstractState {

  private final boolean alreadyMoving;

  DepartingState() {
    this(false);
  }

  DepartingState(boolean alreadyMoving) {
    super(DEPARTING);
    this.alreadyMoving = alreadyMoving;
  }

  @Override
  AbstractState execute() {
    if (!isDepartureFeedbackKnown()) {
      return this;
    }
    LocomotiveBean locomotive = PersistenceFactory.getService().getLocomotive(dispatcher.getLocomotiveId());

    /*
     * Only perform signal handling/start delay when the
     * locomotive is actually departing from standstill.
     *
     * During drive-through PREPNEXTROUTE has already
     * prepared the route and signal.
     */
    if (!alreadyMoving) {
      boolean delay = dispatcher.handleSignal(state);

      if (delay) {
        //delay the start a while
        long startDelayTime = Long.getLong("default.start-delaytime", 2000L);
        Logger.tag(TAG).debug("Dispatcher " + dispatcher.getName() + " Delaying departure by " + startDelayTime + "ms due to signal proccessing...");
        try {
          Thread.sleep(startDelayTime);
        } catch (InterruptedException ie) {
          Thread.currentThread().interrupt();
          Logger.tag(TAG).warn("Dispatcher {} departure delay interrupted!", dispatcher.getName());
          return this;
        }
      }
    }

    if (!isDepartureFeedbackKnown()) {
      return this;
    }
    BlockBean departureBlock = dispatcher.getDepartureBlock();
    BlockBean destinationBlock = dispatcher.getDestinationBlock();
    departureBlock.setBlockState(BlockBean.BlockState.OUTBOUND);
    destinationBlock.setBlockState(BlockBean.BlockState.LOCKED);

    /*
     * Only issue a start-speed command when actually
     * starting from standstill.
     */
    if (!alreadyMoving) {
      //Speed to ~75% or speed 3
      Integer speed3 = locomotive.getSpeedThree();
      if (speed3 == null || speed3 <= 0) {
        speed3 = 75;
      }

      int velocity = Dispatcher.speedPercentageToVelocity(speed3);
      dispatcher.changeLocomotiveVelocity(velocity);
      locomotive.setVelocity(velocity);
    } else {
      Logger.tag(TAG).debug("Dispatcher {} continuing through block {} with velocity {}", dispatcher.getName(), departureBlock.getId(), locomotive.getVelocity());
    }

    departureBlock.setLocomotive(locomotive);
    PersistenceFactory.getService().persist(departureBlock);
    PersistenceFactory.getService().persist(destinationBlock);

    dispatcher.showBlockState(departureBlock);
    dispatcher.showBlockState(destinationBlock);

    Logger.tag(TAG).debug("Dispatcher {} departing in direction: {} Route: {} power: {}%",
            dispatcher.getName(), locomotive.getDirection(), dispatcher.getRouteBean().getId(), locomotive.getVelocity());

    return new RunningState();
  }

  private boolean isDepartureFeedbackKnown() {
    RouteManager routes = dispatcher.getRouteManager();
    var route = dispatcher.getRouteBean();
    return route != null && routes.routeFeedbackIsKnown(route, PersistenceFactory.getService());
  }

  @Override
  void onExit() {

  }

  @Override
  boolean canStopLocomotive() {
    return false;
  }

}
