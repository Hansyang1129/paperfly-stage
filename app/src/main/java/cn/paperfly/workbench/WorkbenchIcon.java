package cn.paperfly.workbench;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** A shared 24-unit grid with refined optical stroke weight and distinct product icons. */
final class WorkbenchIcon extends Drawable {
    enum Kind { BACK, MORE, CLOSE, FULLSCREEN, APPS, COLLECTION, APPEARANCE, SPLIT, MEMORY,
        REMOVE, EXIT, PLUS, CHECK, NEXT, SAVE, RENAME, SHORTCUT, TRASH, IMAGE, MENU, SWITCH_MODE, MULTITASK, LAYOUT_GRID,
        FOLDER, SEARCH, SORT, CHEVRON_DOWN, LIVE, DOCK, KEYBOARD, RESIZE, SCREEN_ON, SIDEBAR }
    private final Kind kind;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    WorkbenchIcon(Kind kind,int color){this.kind=kind;paint.setColor(color);paint.setStrokeWidth(1.75f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);}
    @Override public void draw(Canvas canvas){
        int save=canvas.save();float size=Math.min(getBounds().width(),getBounds().height());
        canvas.translate(getBounds().exactCenterX()-size/2,getBounds().exactCenterY()-size/2);canvas.scale(size/24,size/24);paint.setStyle(Paint.Style.STROKE);
        switch(kind){
            case BACK: line(canvas,14.5f,6.5f,9,12,14.5f,17.5f);break;
            case NEXT: line(canvas,9.5f,6.5f,15,12,9.5f,17.5f);break;
            case MORE: paint.setStyle(Paint.Style.FILL);for(int x=6;x<=18;x+=6)canvas.drawCircle(x,12,1.6f,paint);break;
            case MENU: canvas.drawLine(4,7,20,7,paint);canvas.drawLine(4,12,16.5f,12,paint);canvas.drawLine(4,17,20,17,paint);break;
            case SWITCH_MODE: line(canvas,4.5f,8.5f,19.5f,8.5f,15.5f,4.5f);line(canvas,19.5f,15.5f,4.5f,15.5f,8.5f,19.5f);break;
            case MULTITASK:
                canvas.drawRoundRect(3.5f,4.5f,11.2f,19.5f,2.2f,2.2f,paint);
                canvas.drawRoundRect(13.8f,4.5f,20.5f,10.8f,2.0f,2.0f,paint);
                canvas.drawRoundRect(13.8f,13.2f,20.5f,19.5f,2.0f,2.0f,paint);
                break;
            case LAYOUT_GRID:
                canvas.drawRoundRect(3.5f,4.5f,20.5f,19.5f,2.6f,2.6f,paint);
                canvas.drawLine(3.5f,11.8f,20.5f,11.8f,paint);
                canvas.drawLine(9.5f,4.5f,9.5f,11.8f,paint);
                canvas.drawLine(14.8f,4.5f,14.8f,11.8f,paint);
                break;
            case CLOSE: canvas.drawLine(6.5f,6.5f,17.5f,17.5f,paint);canvas.drawLine(17.5f,6.5f,6.5f,17.5f,paint);break;
            case FULLSCREEN: line(canvas,8.5f,4,4.5f,4,4.5f,8.5f);line(canvas,15.5f,4,19.5f,4,19.5f,8.5f);line(canvas,4.5f,15.5f,4.5f,19.5f,8.5f,19.5f);line(canvas,15.5f,19.5f,19.5f,19.5f,19.5f,15.5f);break;
            case APPS: for(float x=4.5f;x<=14;x+=9)for(float y=4.5f;y<=14;y+=9)canvas.drawRoundRect(x,y,x+6,y+6,1.8f,1.8f,paint);break;
            case LIVE: line(canvas,13,3.5f,5.5f,13,12,13,11,20.5f,18.5f,11,12,11,13,3.5f);break;
            case SCREEN_ON:
                canvas.drawCircle(12,12,4f,paint);
                canvas.drawLine(12,3.2f,12,5.6f,paint);canvas.drawLine(12,18.4f,12,20.8f,paint);
                canvas.drawLine(3.2f,12,5.6f,12,paint);canvas.drawLine(18.4f,12,20.8f,12,paint);
                canvas.drawLine(5.8f,5.8f,7.5f,7.5f,paint);canvas.drawLine(16.5f,16.5f,18.2f,18.2f,paint);
                canvas.drawLine(18.2f,5.8f,16.5f,7.5f,paint);canvas.drawLine(7.5f,16.5f,5.8f,18.2f,paint);
                break;
            case DOCK:
                canvas.drawRoundRect(3.5f,14,20.5f,20,3,3,paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(8,17,1.2f,paint);canvas.drawCircle(12,17,1.2f,paint);canvas.drawCircle(16,17,1.2f,paint);
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawRoundRect(5.5f,4.5f,18.5f,11,2,2,paint);
                break;
            case KEYBOARD:
                canvas.drawRoundRect(3,6,21,18,2.8f,2.8f,paint);
                canvas.drawLine(7.5f,14.5f,16.5f,14.5f,paint);
                paint.setStyle(Paint.Style.FILL);
                for(float x=7;x<=17;x+=3.3f)canvas.drawCircle(x,10.2f,1.05f,paint);
                break;
            case RESIZE:
                line(canvas,19,11,19,19,11,19);
                canvas.drawLine(18.5f,18.5f,12,12,paint);
                break;
            case SIDEBAR:
                canvas.drawRoundRect(3.5f,4.5f,20.5f,19.5f,2.5f,2.5f,paint);
                canvas.drawLine(9f,4.5f,9f,19.5f,paint);
                break;
            case COLLECTION: canvas.drawRoundRect(3.5f,7.5f,16.5f,20,2.5f,2.5f,paint);line(canvas,7.5f,4,19.5f,4,20.5f,5,20.5f,16.5f);break;
            case FOLDER: line(canvas,4,7,9.5f,7,11.5f,9,20,9,20,18.5f,4,18.5f,4,7);break;
            case SEARCH: canvas.drawCircle(10.5f,10.5f,6,paint);canvas.drawLine(15,15,19.5f,19.5f,paint);break;
            case SORT: line(canvas,4.5f,7,19.5f,7);line(canvas,4.5f,12,15,12);line(canvas,4.5f,17,10.5f,17);break;
            case CHEVRON_DOWN: line(canvas,6.5f,9.5f,12,15,17.5f,9.5f);break;
            case APPEARANCE: canvas.drawCircle(12,12,8,paint);paint.setStyle(Paint.Style.FILL);canvas.drawArc(4,4,20,20,-90,180,true,paint);break;
            case SPLIT: canvas.drawRoundRect(3.5f,5,20.5f,19,2.5f,2.5f,paint);canvas.drawLine(11.5f,5,11.5f,19,paint);break;
            case MEMORY: canvas.drawRoundRect(6,6,18,18,2.2f,2.2f,paint);canvas.drawRoundRect(9.5f,9.5f,14.5f,14.5f,1,1,paint);for(int x=8;x<=16;x+=4){canvas.drawLine(x,3,x,6,paint);canvas.drawLine(x,18,x,21,paint);canvas.drawLine(3,x,6,x,paint);canvas.drawLine(18,x,21,x,paint);}break;
            case REMOVE: canvas.drawRoundRect(4,5,20,19,2.5f,2.5f,paint);canvas.drawLine(8,12,16,12,paint);break;
            case EXIT: line(canvas,10,4.5f,4.5f,4.5f,4.5f,19.5f,10,19.5f);canvas.drawLine(10,12,20.5f,12,paint);line(canvas,16.5f,8,20.5f,12,16.5f,16);break;
            case PLUS: canvas.drawLine(5.5f,12,18.5f,12,paint);canvas.drawLine(12,5.5f,12,18.5f,paint);break;
            case CHECK: line(canvas,5,12,10,17,19,7);break;
            case SAVE: canvas.drawRoundRect(4,4,20,20,2.5f,2.5f,paint);canvas.drawRect(8,4,16,9,paint);canvas.drawRect(8,14,16,20,paint);break;
            case RENAME: line(canvas,5,15,16,4,20,8,9,19,4,20,5,15);canvas.drawLine(13,7,17,11,paint);break;
            case SHORTCUT: line(canvas,13,4,20,4,20,11);canvas.drawLine(20,4,10,14,paint);line(canvas,8,5,4,5,4,20,19,20,19,16);break;
            case TRASH: line(canvas,5,7,19,7);line(canvas,7,7,8,20,16,20,17,7);line(canvas,9,7,9,4,15,4,15,7);canvas.drawLine(11,10,11,16,paint);canvas.drawLine(14,10,14,16,paint);break;
            case IMAGE: canvas.drawRoundRect(3,4,21,20,2.5f,2.5f,paint);canvas.drawCircle(8,9,1.5f,paint);line(canvas,4,18,10,12,14,16,17,13,20,16);break;
        }
        canvas.restoreToCount(save);
    }
    private void line(Canvas canvas,float... points){path.rewind();path.moveTo(points[0],points[1]);for(int i=2;i<points.length;i+=2)path.lineTo(points[i],points[i+1]);canvas.drawPath(path,paint);}
    @Override public void setAlpha(int alpha){paint.setAlpha(alpha);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
