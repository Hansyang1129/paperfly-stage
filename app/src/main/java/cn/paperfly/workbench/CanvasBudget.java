package cn.paperfly.workbench;

import java.util.HashMap;
import java.util.Map;

final class CanvasBudget {
    static final long SESSION_PIXEL_BUDGET=40_000_000L;
    /** High-performance mode: every window gets native pixels, memory permitting. */
    static final long UNLIMITED_BUDGET=Long.MAX_VALUE;
    private final long limit;
    private long used;
    private final Map<Integer,Reservation> reservations=new HashMap<>();
    CanvasBudget(){this(SESSION_PIXEL_BUDGET);}
    CanvasBudget(long limit){this.limit=limit;}
    boolean reserve(int windowId,long nativePixels,long legacyPixels){
        Reservation existing=reservations.get(windowId);
        if(existing!=null)return existing.nativePixels;
        boolean nativePixelsAllowed=reservations.isEmpty()||used+nativePixels<=limit;
        Reservation reservation=new Reservation(nativePixelsAllowed,nativePixelsAllowed?nativePixels:legacyPixels);
        used+=reservation.pixels;reservations.put(windowId,reservation);
        return nativePixelsAllowed;
    }
    /** Optional phone scaling can replace the current reservation, never upgrade a fallback. */
    boolean canFitNative(int windowId,long pixels){
        Reservation current=reservations.get(windowId);
        return current!=null&&current.nativePixels&&pixels>0&&pixels<=limit-(used-current.pixels);
    }
    void updatePixels(int windowId,long pixels){
        Reservation existing=reservations.get(windowId);
        if(existing==null||pixels<=0||existing.pixels==pixels)return;
        used+=pixels-existing.pixels;
        reservations.put(windowId,new Reservation(existing.nativePixels,pixels));
    }
    void release(int windowId){
        Reservation removed=reservations.remove(windowId);
        if(removed!=null)used-=removed.pixels;
    }
    void clear(){
        reservations.clear();
        used=0;
    }
    private static final class Reservation{
        final boolean nativePixels;final long pixels;
        Reservation(boolean nativePixels,long pixels){this.nativePixels=nativePixels;this.pixels=pixels;}
    }
}
