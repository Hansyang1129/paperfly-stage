package cn.paperfly.workbench;

import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class RailActivityPolicyTest {
    private static RailActivityPolicy.Card card(String id,boolean primary,boolean ready,int... displays){
        return card(id,primary,ready,ready,displays);
    }
    private static RailActivityPolicy.Card card(String id,boolean primary,boolean ready,boolean pauseReady,int... displays){
        return new RailActivityPolicy.Card(id,primary,ready,pauseReady,displays);
    }
    private static List<RailActivityPolicy.Card> cards(RailActivityPolicy.Card... cards){
        return Arrays.asList(cards);
    }
    private static void complete(RailActivityPolicy policy,RailActivityPolicy.Request request){
        assertNotNull(request);
        assertTrue(policy.complete(request,true));
    }

    @Test public void sideWithoutFirstFrameStaysLive(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        RailActivityPolicy.Card side=card("side",false,true,gate.pauseReady(0),20);
        assertNull(policy.sync(cards(card("main",true,true,10),side),true));
        assertFalse(policy.isPaused(20));
    }

    @Test public void skippedPauseKeepsTheWholeCardLiveWhenItsPreviewCannotBeRead(){
        RailActivityPolicy policy=new RailActivityPolicy();
        policy.setKeepActive(false);
        RailActivityPolicy.Card main=card("main",true,true,10);
        RailActivityPolicy.Card side=card("side",false,true,20,21);
        RailActivityPolicy.Request pending=policy.sync(cards(main,side),true);
        assertTrue(policy.inactive(20));
        assertTrue(policy.inactive(21));

        policy.cancelUndispatchedPause(pending);

        assertFalse(policy.inactive(20));
        assertFalse(policy.inactive(21));
        assertNull(policy.sync(cards(main,card("side",false,true,false,20,21)),true));
        assertNotNull(policy.sync(cards(main,side),true));
    }

    @Test public void pausedSurfaceWithZeroFramesCanResume(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        RailActivityPolicy.Card main=card("main",true,true,10);
        complete(policy,policy.sync(cards(main,card("side",false,true,gate.pauseReady(1),20)),true));
        RailActivityPolicy.Card rebuilt=card("side",false,true,gate.pauseReady(0),20);
        RailActivityPolicy.Request resume=policy.resume(rebuilt);
        assertNotNull("pauseReady 只限制自动暂停，不能阻断 Surface 重建后的主动恢复",resume);
        assertTrue(resume.active());assertArrayEquals(new int[]{20},resume.displays());
        assertTrue(policy.complete(resume,true));assertFalse(policy.isPaused(20));
    }

    @Test public void frameGateResetAllowsAutomaticPauseAfterSurfaceRebind(){
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        gate.resizeResumed(12,12);
        assertFalse(gate.pauseReady(1));
        gate.reset();
        assertFalse(gate.pauseReady(0));
        assertTrue(gate.pauseReady(1));
    }

    @Test public void resizeFrameArrivalAllowsOneAutomaticPauseSync(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        RailActivityPolicy.Card main=card("main",true,true,10);
        gate.resizeResumed(12,12);
        RailActivityPolicy.Card waiting=card("side",false,true,gate.pauseReady(12),20);
        assertNull("本次 resize 后没有新帧时保持实时",policy.sync(cards(main,waiting),true));
        assertTrue("首个有效新帧只请求一次策略同步",gate.onFrame(13));
        RailActivityPolicy.Card arrived=card("side",false,true,gate.pauseReady(13),20);
        RailActivityPolicy.Request pause=policy.sync(cards(main,arrived),true);
        assertNotNull(pause);assertFalse(pause.active());
        assertFalse("后续普通帧不能重复触发暂停 Binder",gate.onFrame(14));
    }

    @Test public void frameBeforeResizeCallbackAllowsPauseWithoutAnotherFrame(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        gate.resizeResumed(12,13);
        assertTrue("回调前已经到达的新帧必须满足本次门槛",gate.pauseReady(13));
        RailActivityPolicy.Request pause=policy.sync(cards(card("main",true,true,10),card("side",false,true,gate.pauseReady(13),20)),true);
        assertNotNull("不能重复等待下一帧",pause);assertFalse(pause.active());
        assertFalse("没有待帧门槛时不产生额外同步",gate.onFrame(14));
    }

    @Test public void staticWindowAfterResizeRemainsLive(){
        RailActivityPolicy.FrameGate gate=new RailActivityPolicy.FrameGate();
        gate.resizeResumed(8,8);
        assertFalse(gate.pauseReady(8));
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        assertNull(policy.sync(cards(card("main",true,true,10),card("side",false,true,gate.pauseReady(8),20)),true));
    }

    @Test public void defaultPausesSettledSideCardsAndKeepActiveRestoresLive(){
        RailActivityPolicy policy=new RailActivityPolicy();
        assertFalse(policy.keepActive());
        List<RailActivityPolicy.Card> state=cards(card("main",true,true,10),card("side",false,true,20));
        RailActivityPolicy.Request pause=policy.sync(state,true);
        assertNotNull(pause);assertFalse(pause.active());
        policy.setKeepActive(true);
        assertTrue(policy.keepActive());
        RailActivityPolicy.Request resume=policy.sync(state,true);
        assertNotNull(resume);assertTrue(resume.active());
        complete(policy,resume);
        assertNull(policy.sync(state,true));
    }

    @Test public void settledSideCardPausesAsOneWholeCardDisplayArray(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        assertNull(policy.sync(cards(card("main",true,true,10,11),card("side",false,true,20,21)),false));
        RailActivityPolicy.Request request=policy.sync(cards(card("main",true,true,10,11),card("side",false,true,20,21)),true);
        assertNotNull(request);assertFalse(request.active());assertArrayEquals(new int[]{20,21},request.displays());
        complete(policy,request);
        assertTrue(policy.isPaused(20));assertTrue(policy.isPaused(21));
        assertFalse(policy.isPaused(10));assertFalse(policy.isPaused(11));
        assertNull(policy.sync(cards(card("main",true,true,10,11),card("side",false,true,20,21)),true));
    }

    @Test public void pausedCardThatBecomesPrimaryResumesBeforeOldPrimaryPauses(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card oldMain=card("old",true,true,10,11),newMain=card("new",false,true,20,21);
        complete(policy,policy.sync(cards(oldMain,newMain),true));
        RailActivityPolicy.Request resume=policy.sync(cards(card("new",true,true,20,21),card("old",false,true,10,11)),true);
        assertNotNull(resume);assertTrue(resume.active());assertArrayEquals(new int[]{20,21},resume.displays());
        complete(policy,resume);
        RailActivityPolicy.Request pause=policy.sync(cards(card("new",true,true,20,21),card("old",false,true,10,11)),true);
        assertNotNull(pause);assertFalse(pause.active());assertArrayEquals(new int[]{10,11},pause.displays());
        complete(policy,pause);
        assertFalse(policy.isPaused(20));assertFalse(policy.isPaused(21));
    }

    @Test public void selectionResumesWholeCardBeforeOriginalSelectCanRun(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20,21);
        complete(policy,policy.sync(cards(card("main",true,true,10),side),true));
        RailActivityPolicy.Request resume=policy.resume(side);
        assertNotNull(resume);assertTrue(resume.active());assertArrayEquals(new int[]{20,21},resume.displays());
        assertTrue(policy.complete(resume,true));
        assertFalse(policy.isPaused(20));assertFalse(policy.isPaused(21));
    }

    @Test public void selectingSideDuringInflightPauseStillQueuesResume(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20);
        RailActivityPolicy.Request pause=policy.sync(cards(card("main",true,true,10),side),true);
        RailActivityPolicy.Request resume=policy.resume(side);
        assertNotNull(resume);assertTrue(resume.active());
        assertFalse(policy.complete(pause,true));
        assertTrue(policy.complete(resume,true));assertFalse(policy.isPaused(20));
    }

    @Test public void rapidSelectionAndImmediateNewerActionRejectLateContinuation(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card first=card("first",false,true,20),second=card("second",false,true,30),main=card("main",true,true,10);
        complete(policy,policy.sync(cards(main,first,second),true));
        RailActivityPolicy.Request old=policy.resume(first);
        assertNull(policy.resume(main));
        assertFalse(policy.complete(old,true));
        RailActivityPolicy.Request newer=policy.resume(second);
        RailActivityPolicy.Request latest=policy.resume(first);
        assertFalse(policy.complete(newer,true));
        assertTrue(policy.complete(latest,true));
    }

    @Test public void structuralChangeInvalidatesLateSelectionOrMerge(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20);
        complete(policy,policy.sync(cards(card("main",true,true,10),side),true));
        RailActivityPolicy.Request pending=policy.resume(side);
        policy.invalidate();
        assertFalse(policy.complete(pending,true));
    }

    @Test public void failedResumeKeepsPausedStateSoExistingPrimaryStaysUsable(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20);
        complete(policy,policy.sync(cards(card("main",true,true,10),side),true));
        RailActivityPolicy.Request resume=policy.resume(side);
        assertTrue(policy.complete(resume,false));assertTrue(policy.isPaused(20));
    }

    @Test public void failedPauseDoesNotHideCardOrClaimPaused(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Request pause=policy.sync(cards(card("main",true,true,10),card("side",false,true,20)),true);
        assertTrue(policy.complete(pause,false));assertFalse(policy.isPaused(20));
    }

    @Test public void dragIntoPrimaryUsesSameWholeCardResumeBarrier(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card dragged=card("dragged",false,true,20,21);
        complete(policy,policy.sync(cards(card("main",true,true,10),dragged),true));
        RailActivityPolicy.Request beforeMerge=policy.resume(dragged);
        assertNotNull(beforeMerge);assertTrue(beforeMerge.active());assertArrayEquals(new int[]{20,21},beforeMerge.displays());
        assertTrue(policy.complete(beforeMerge,true));
    }

    @Test public void unreadyCardWaitsForReadyBeforePauseDecision(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        assertNull(policy.sync(cards(card("main",true,true,10),card("side",false,false,20)),true));
        assertFalse(policy.isPaused(20));
        RailActivityPolicy.Request ready=policy.sync(cards(card("main",true,true,10),card("side",false,true,20)),true);
        assertNotNull(ready);assertFalse(ready.active());
    }

    @Test public void enablingKeepActiveResumesPreviouslyPausedCards(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        List<RailActivityPolicy.Card> state=cards(card("main",true,true,10),card("side",false,true,20));
        complete(policy,policy.sync(state,true));policy.setKeepActive(true);
        RailActivityPolicy.Request resume=policy.sync(state,true);
        assertNotNull(resume);assertTrue(resume.active());assertArrayEquals(new int[]{20},resume.displays());
        complete(policy,resume);assertNull(policy.sync(state,true));
    }

    @Test public void resizeResumeClearsOnlyThatDisplayAndRemovalForgetsState(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        complete(policy,policy.sync(cards(card("main",true,true,10),card("side",false,true,20,21)),true));
        policy.resumed(20);assertFalse(policy.isPaused(20));assertTrue(policy.isPaused(21));
        policy.forget(21);assertFalse(policy.isPaused(21));
    }

    @Test public void stalePauseSuccessRefreshesVisualsWithoutRunningContinuation(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card main=card("main",true,true,10),side=card("side",false,true,20);
        List<RailActivityPolicy.Card> state=cards(main,side);
        RailActivityPolicy.Request pause=policy.sync(state,true);assertNotNull(pause);
        assertNull(policy.resume(main));
        RailActivityPolicy.Completion completion=policy.finish(pause,true);
        assertFalse(completion.current());
        assertTrue("过期暂停成功也必须按 policy 刷新假实时画面",completion.refreshVisuals());
        assertTrue(policy.isPaused(20));
        assertNull("后续 sync 不再产生请求，不能依赖它修复视觉",policy.sync(state,true));
    }

    @Test public void pausedPromotionResumesBeforeSettledAndBlocksInputUntilSuccess(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20);
        complete(policy,policy.sync(cards(card("main",true,true,10),side),true));
        RailActivityPolicy.Card promoted=card("side",true,true,20);
        assertTrue(policy.inactive(20));assertTrue(policy.needsResume(promoted));
        RailActivityPolicy.Request resume=policy.sync(cards(promoted),false);
        assertNotNull("主卡提升不能等待动画 settled",resume);assertTrue(resume.active());
        assertTrue("恢复成功前继续阻断焦点和输入",policy.needsResume(promoted));
        assertTrue(policy.finish(resume,true).current());
        assertFalse(policy.needsResume(promoted));assertFalse(policy.inactive(20));
    }

    @Test public void pausingPromotionResumesImmediatelyAndTapCanRetryFailure(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20);
        RailActivityPolicy.Request pause=policy.sync(cards(card("main",true,true,10),side),true);
        assertNotNull(pause);RailActivityPolicy.Card promoted=card("side",true,true,20);
        assertTrue("pausing 同样是不活动状态",policy.inactive(20));assertTrue(policy.needsResume(promoted));
        RailActivityPolicy.Request resume=policy.sync(cards(promoted),false);
        assertNotNull("暂停中的新主卡必须立即建立恢复屏障",resume);assertTrue(resume.active());
        assertFalse(policy.finish(pause,true).current());assertTrue(policy.needsResume(promoted));
        assertTrue(policy.finish(resume,false).current());
        assertTrue("失败保留新主卡现场且继续禁止输入",policy.needsResume(promoted));
        RailActivityPolicy.Request retry=policy.resume(promoted);
        assertNotNull("下一次点按显式重试",retry);assertTrue(retry.active());
        assertTrue(policy.finish(retry,true).current());assertFalse(policy.needsResume(promoted));
    }

    @Test public void pauseFailureRequiresRecoveryEvenWithKeepActiveAndFailureIsNotSuccess(){
        RailActivityPolicy policy=new RailActivityPolicy();policy.setKeepActive(false);
        RailActivityPolicy.Card side=card("side",false,true,20);List<RailActivityPolicy.Card> state=cards(card("main",true,true,10),side);
        RailActivityPolicy.Request pause=policy.sync(state,true);assertNotNull(pause);
        RailActivityPolicy.Completion failed=policy.finish(pause,false);
        assertTrue(failed.current());assertFalse(failed.refreshVisuals());
        policy.setKeepActive(true);
        RailActivityPolicy.Request recovery=policy.sync(state,true);
        assertNotNull("暂停结果未知时即使 keepActive=true 也必须主动恢复",recovery);assertTrue(recovery.active());
        assertTrue(policy.needsResume(side));assertTrue(policy.inactive(20));
        assertTrue("当前恢复失败由 UI 失败闩锁阻止自动重试",policy.finish(recovery,false).current());
        assertTrue("失败不能清除未知态",policy.needsResume(side));
        RailActivityPolicy.Request retry=policy.resume(side);assertNotNull(retry);assertTrue(retry.active());
        assertTrue(policy.finish(retry,true).current());
        assertFalse(policy.needsResume(side));assertFalse(policy.inactive(20));
        assertNull(policy.sync(state,true));
    }

    @Test public void escapeGuardIgnoresInFlightFramesAndCapsRepauseAttempts(){
        RailActivityPolicy.EscapeGuard guard=new RailActivityPolicy.EscapeGuard();
        assertFalse(guard.onFrame(5000L));
        guard.onPaused(1000L);
        assertFalse("暂停后刚到达的在途帧不能误判逃逸",guard.onFrame(1000L+RailActivityPolicy.EscapeGuard.SETTLE_MS-1L));
        assertTrue("稳定期后仍有新帧必须触发重暂停",guard.onFrame(1000L+RailActivityPolicy.EscapeGuard.SETTLE_MS));
        assertFalse("冷却期内不能连续触发",guard.onFrame(1000L+RailActivityPolicy.EscapeGuard.SETTLE_MS+RailActivityPolicy.EscapeGuard.COOLDOWN_MS-1L));
        long second=1000L+RailActivityPolicy.EscapeGuard.SETTLE_MS+RailActivityPolicy.EscapeGuard.COOLDOWN_MS;
        assertTrue(guard.onFrame(second));
        long third=second+RailActivityPolicy.EscapeGuard.COOLDOWN_MS;
        assertTrue(guard.onFrame(third));
        assertFalse("超过最大重暂停次数后必须停手，防止循环",guard.onFrame(third+RailActivityPolicy.EscapeGuard.COOLDOWN_MS*2));
        guard.onResumedOrReset();
        guard.onPaused(50000L);
        assertTrue("恢复后再次进入暂停必须重置预算",guard.onFrame(50000L+RailActivityPolicy.EscapeGuard.SETTLE_MS));
    }
}
