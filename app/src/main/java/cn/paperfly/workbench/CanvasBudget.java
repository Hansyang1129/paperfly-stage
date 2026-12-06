package cn.paperfly.workbench;

import java.util.HashMap;
import java.util.Map;

final class CanvasBudget {
    private static final long SESSION_PIXEL_BUDGET=40_000_000L;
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
    private static final class Reservation{
        final boolean nativePixels;final long pixels;
        Reservation(boolean nativePixels,long pixels){this.nativePixels=nativePixels;this.pixels=pixels;}
    }
}
