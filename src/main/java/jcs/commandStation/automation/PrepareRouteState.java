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
import static jcs.commandStation.automation.AbstractState.State.PREPROUTE;
import static jcs.commandStation.automation.RailController.TAG;
import jcs.entities.BlockBean;
import jcs.entities.LocomotiveBean;
import jcs.entities.StationBean;
import jcs.persistence.PersistenceFactory;
import org.tinylog.Logger;

/**
 * Lock the route, set the block states and turnout directions
 */
class PrepareRouteState extends AbstractState {

  private final CompletableFuture<RouteManager.Reservation> reservationResult = new CompletableFuture<>();
  private volatile boolean canDepart;
  private boolean routeReservationStarted;

  PrepareRouteState() {
    super(PREPROUTE);
  }

  @Override
  void onEnter(Dispatcher dispatcher) {
    super.onEnter(dispatcher);

    //Check if we can depart. Departure could be determined when the departure block is part of a Station.
    //If the is the case, should the Station act as a FIFO, or can we just leave based on the numbers?    
    BlockBean departureBlock = dispatcher.getDepartureBlock();
    StationBean station = dispatcher.getStation(departureBlock);
    if (station != null) {
      int minLocCount = station.getMinLocomotives();
      if (minLocCount > 0) {
        int locCount = PersistenceFactory.getService().getLocomotiveCount(station).intValue();
        if (minLocCount <= locCount) {
          //The station has enough locomotives check whether this dispatcher is for the first locomotive to leave
          if (station.isFifo()) {
            Long firstToLeaveLocomotiveId = PersistenceFactory.getService().getFirstLocomotiveId(station);
            canDepart = dispatcher.getLocomotiveId().equals(firstToLeaveLocomotiveId);

            if (!canDepart) {
              Logger.tag(TAG).debug("Dispatcher " + dispatcher.getName() + " is not the first to leave Station " + station.getName() + "...");
            }
          } else {
            canDepart = true;
          }
        }
      } else {
        canDepart = true;
      }
    } else {
      canDepart = true;
    }
  }

  @Override
  AbstractState execute() {
    boolean stopping = dispatcher.getStateMachine().isRequestStop() || !dispatcher.getRailController().isAutoModeActive();
    if (stopping) {
      if (routeReservationStarted && !reservationResult.isDone()) {
        return this; // Let the reservation worker finish cancelling before going idle.
      }
      return new IdleState();
    }

    if (!canDepart) {
      return new WaitingState();
    }

    if (!routeReservationStarted) {
      BlockBean departureBlock = dispatcher.getDepartureBlock();
      LocomotiveBean locomotiveBean = dispatcher.getLocomotiveBean();

      Logger.tag(TAG).debug("Dispatcher {} in state {} Locomotive Dir.: {}. Will search for route from block {} in logical Dir.: {} Arrival side is {}",
              dispatcher.getName(), getName(), locomotiveBean.getDirection().getDirection(),
              departureBlock.getId(), departureBlock.getLogicalDirection(), departureBlock.getArrivalSuffix());

      routeReservationStarted = true;

      dispatcher.getRouteManager().searchAndReserveRouteAsync(reservation -> {
        reservationResult.complete(reservation);
        dispatcher.wakeup();
      });
      return this;
    }

    if (!reservationResult.isDone()) {
      return this;
    }

    RouteManager.Reservation reservation = reservationResult.getNow(null);
    if (reservation != null && reservation.accept()) {
      dispatcher.getRouteManager().showRoute(dispatcher.getRouteBean(), Color.magenta);
      dispatcher.handleSignal(state);

      return new DepartingState(false);
    } else {
      //Go back to waiting and try again
      return new WaitingState();
    }
  }

  @Override
  void onExit() {
    reservationResult.thenAccept(reservation -> {
      if (reservation != null) {
        reservation.cancel();
      }
    });
  }

  @Override
  boolean canStopLocomotive() {
    return false;
  }

}
