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

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import jcs.entities.LocomotiveBean;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.mockito.Mockito.*;

class StateMachineConnectionLossTest {

  @Test
  void suspensionPreservesCurrentStateWithoutResettingRoutes() {
    Dispatcher dispatcher = mock(Dispatcher.class);
    AbstractState state = mock(AbstractState.class);
    StateMachine machine = new StateMachine(dispatcher, state);

    machine.suspendForConnectionLoss();

    assertTrue(machine.isSuspendedForConnectionLoss());
    assertSame(state, machine.getCurrentState());
    assertFalse(machine.isRunning());
    verify(dispatcher, never()).resetRoute(any());
    verify(dispatcher, never()).changeLocomotiveVelocity(anyDouble());
  }

  @Test
  @Timeout(10)
  void runningStateMachinePausesAndResumesWithoutLosingState() throws Exception {
    Dispatcher dispatcher = mock(Dispatcher.class);
    RailController railController = mock(RailController.class);
    LocomotiveBean locomotive = mock(LocomotiveBean.class);
    IdleState idle = mock(IdleState.class);
    AbstractState state = mock(AbstractState.class);

    when(dispatcher.getRailController()).thenReturn(railController);
    when(railController.isAutoModeActive()).thenReturn(true);
    when(dispatcher.getThreadGroup()).thenReturn(new ThreadGroup("TEST-RAIL-CONTROLLER"));
    when(dispatcher.getLocomotiveBean()).thenReturn(locomotive);
    when(locomotive.getName()).thenReturn("TEST-LOCO");
    when(idle.getName()).thenReturn("Idle");
    when(idle.execute()).thenReturn(state);
    when(state.getName()).thenReturn("Running");
    // Change the stop permission without re-stubbing a mock used by the runner.
    AtomicBoolean canStop = new AtomicBoolean(false);
    when(state.canStopLocomotive()).thenAnswer(invocation -> canStop.get());

    CountDownLatch enteredRunning = new CountDownLatch(1);
    CountDownLatch releaseFirstExecution = new CountDownLatch(1);
    CountDownLatch resumedExecution = new CountDownLatch(1);
    AtomicInteger executionCount = new AtomicInteger();
    AtomicReference<Thread> runner = new AtomicReference<>();
    when(state.execute()).thenAnswer(invocation -> {
      runner.set(Thread.currentThread());
      int count = executionCount.incrementAndGet();
      if (count == 1) {
        enteredRunning.countDown();
        assertTrue(releaseFirstExecution.await(2, TimeUnit.SECONDS),
                "Test did not release the first state execution");
      } else {
        resumedExecution.countDown();
      }
      return state;
    });

    StateMachine machine = new StateMachine(dispatcher, idle);
    try {
      machine.startStateMachineThread();

      assertTrue(enteredRunning.await(2, TimeUnit.SECONDS),
              "State machine did not reach the running state");
      assertTrue(machine.isRunning());
      assertSame(state, machine.getCurrentState());

      machine.suspendForConnectionLoss();

      Thread thread = runner.get();
      assertNotNull(thread);
      assertTrue(thread.isAlive(), "Connection loss should pause, not terminate, the runner");
      assertTrue(machine.isRunning());
      assertTrue(machine.isSuspendedForConnectionLoss());
      assertSame(state, machine.getCurrentState());

      // Let the in-progress execute call return, then confirm the runner waits
      // while disconnected instead of advancing the current state.
      releaseFirstExecution.countDown();
      Thread.sleep(100);
      assertEquals(1, executionCount.get(), "State machine advanced while suspended");
      verify(dispatcher, never()).resetRoute(any());
      verify(dispatcher, never()).changeLocomotiveVelocity(anyDouble());

      machine.resumeAfterConnectionRestored();
      assertTrue(resumedExecution.await(2, TimeUnit.SECONDS),
              "State machine did not resume after connection restoration");
      assertFalse(machine.isSuspendedForConnectionLoss());
      assertSame(state, machine.getCurrentState());

      // End the test runner explicitly; connection loss itself must not do so.
      canStop.set(true);
      machine.stopStateMachineThread();
      thread.join(2500);
      assertFalse(thread.isAlive(), "State machine did not stop after the explicit stop request");
    } finally {
      canStop.set(true);
      machine.stopStateMachineThread();
      machine.resumeAfterConnectionRestored();
      releaseFirstExecution.countDown();
      Thread thread = runner.get();
      if (thread != null) {
        thread.join(2500);
      }
    }
  }
}
