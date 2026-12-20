package io.github.robotou.remote;

import javax.swing.*;
import java.awt.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Run only under a dedicated Xvfb display, never on the user's desktop. */
public final class VirtualDisplay {
    public static void main(String[] args) throws Exception {
        if(!"yes".equals(System.getenv("ROBOTOU_TEST_XVFB")))throw new IllegalStateException("Requires dedicated Xvfb");
        JTextField text=new JTextField();
        JButton button=new JButton("Click");
        CountDownLatch clicked=new CountDownLatch(1);
        button.addActionListener(e->clicked.countDown());
        JFrame test=new JFrame("Robotou test");
        try{
            SwingUtilities.invokeAndWait(()->{
                test.setLayout(new GridLayout(2,1));
                test.setBounds(100,100,320,160);
                test.add(text);test.add(button);test.setVisible(true);
                text.requestFocusInWindow();
            });
            Robot sync=new Robot();
            sync.waitForIdle();sync.delay(250);
            if(!text.hasFocus())throw new AssertionError("No keyboard focus");
            try(Controls keys=new Controls(Controls.localDesktop())){
                keys.keyboard(new byte[]{2,0,4,0,0,0,0,0});
                keys.keyboard(new byte[8]);
                sync.waitForIdle();
                if(!"A".equals(text.getText()))throw new AssertionError("Shift+A");
                Point target=button.getLocationOnScreen();
                sync.mouseMove(target.x-5,target.y-5);
                keys.mouse(new byte[]{0,20,20,0});
                keys.mouse(new byte[]{1,0,0,0});
                keys.mouse(new byte[4]);
                if(!clicked.await(2,TimeUnit.SECONDS))throw new AssertionError("Click");
            }
            DesktopFrames.Frame frame=DesktopFrames.primary().capture();
            var image=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(frame.jpeg()));
            if(image==null||image.getWidth()>Pairing.MAX_WIDTH||image.getHeight()>Pairing.MAX_HEIGHT)
                throw new AssertionError("Bad frame");
            System.out.println("Virtual display received Shift+A, pointer movement and click. Frame "+image.getWidth()+" x "+image.getHeight());
        }finally{SwingUtilities.invokeAndWait(test::dispose);}
    }
}
