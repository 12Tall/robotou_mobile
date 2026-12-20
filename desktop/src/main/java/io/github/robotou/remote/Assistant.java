package io.github.robotou.remote;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.net.*;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.FutureTask;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** No tray, background service or auto-accept. The local user owns the session. */
public final class Assistant {
    private static String t(String en,String zh){return Locale.getDefault().getLanguage().equals("zh")?zh:en;}
    private final JFrame frame=new JFrame(t("Robotou · Desktop helper","Robotou · 电脑助手"));
    private final JComboBox<InterfaceAddress> addresses=new JComboBox<>();
    private final JLabel qr=new JLabel("",SwingConstants.CENTER);
    private final JLabel pin=new JLabel(" ",SwingConstants.CENTER);
    private final JLabel status=new JLabel(" ",SwingConstants.CENTER);
    private final JButton action=new JButton();
    private final JButton refresh=new JButton(t("Refresh","刷新"));
    private final JLabel sharing=new JLabel(t("● Sharing main screen","● 正在共享主屏幕"));
    private final JButton endShare=new JButton(t("Stop","停止"));
    private final JPanel panel=new JPanel(new BorderLayout(8,14));
    private volatile Receiver receiver;
    private volatile int generation;

    public static void main(String[] args){
        SwingUtilities.invokeLater(()->new Assistant().show());
    }
    private void show(){
        frame.setMinimumSize(new Dimension(440,470));
        endShare.addActionListener(e->{stop();idle(t("Disconnected","已断开"));});
        sharing.setForeground(new Color(166,40,33));
        frame.addWindowStateListener(e->{
            if(frame.getContentPane()!=panel&&(e.getNewState()&Frame.ICONIFIED)!=0){
                stop();idle(t("Sharing stopped","已停止共享"));
            }
        });
        panel.setBorder(new EmptyBorder(20,24,20,24));
        JPanel top=new JPanel(new BorderLayout(10,0));
        addresses.setRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> list,Object value,int i,boolean selected,boolean focused){
                if(value instanceof InterfaceAddress a){
                    String name="";
                    try{name=NetworkInterface.getByInetAddress(a.getAddress()).getName();}catch(Exception ignored){}
                    value=a.getAddress().getHostAddress()+"   ·   "+name;
                }
                return super.getListCellRendererComponent(list,value,i,selected,focused);
            }
        });
        top.add(addresses);top.add(refresh,BorderLayout.EAST);panel.add(top,BorderLayout.NORTH);
        qr.setPreferredSize(new Dimension(376,264));
        panel.add(qr);
        JPanel bottom=new JPanel(new GridLayout(3,1,0,6));
        pin.setFont(new Font(Font.MONOSPACED,Font.BOLD,20));
        bottom.add(pin);bottom.add(status);bottom.add(action);
        panel.add(bottom,BorderLayout.SOUTH);
        frame.setContentPane(panel);
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter(){
            @Override public void windowClosing(WindowEvent event){stop();frame.dispose();}
        });
        action.addActionListener(e->{if(receiver==null)start();else{stop();idle(t("Disconnected","已断开"));}});
        refresh.addActionListener(e->reload());
        addresses.addActionListener(e->{if(addresses.isEnabled())start();});
        frame.pack();frame.setLocationRelativeTo(null);frame.setVisible(true);
        reload();
    }
    private void reload(){
        stop();
        addresses.setEnabled(false);
        addresses.removeAllItems();
        try{
            for(NetworkInterface nic:Collections.list(NetworkInterface.getNetworkInterfaces())){
                if(!nic.isUp()||nic.isLoopback())continue;
                for(InterfaceAddress a:nic.getInterfaceAddresses()){
                    InetAddress ip=a.getAddress();
                    if(ip instanceof Inet4Address&&(ip.isSiteLocalAddress()||ip.isLinkLocalAddress()))addresses.addItem(a);
                }
            }
        }catch(SocketException ignored){}
        addresses.setEnabled(true);
        start();
    }
    private void stop(){
        generation++;
        Receiver old=receiver;
        receiver=null;
        if(old!=null)old.close();
    }
    private void idle(String message){
        if(frame.getContentPane()!=panel){
            frame.setAlwaysOnTop(false);frame.setContentPane(panel);
            frame.setMinimumSize(new Dimension(440,470));frame.pack();frame.setLocationRelativeTo(null);
        }
        qr.setIcon(null);qr.setText("Robotou");pin.setText(" ");
        status.setText(message);addresses.setEnabled(true);refresh.setEnabled(true);
        action.setText(t("Pair again","重新配对"));action.setEnabled(addresses.getItemCount()>0);
    }
    static BufferedImage qr(String data) throws Exception {
        var matrix=new QRCodeWriter().encode(data,BarcodeFormat.QR_CODE,264,264);
        BufferedImage image=new BufferedImage(264,264,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<264;y++)for(int x=0;x<264;x++)image.setRGB(x,y,matrix.get(x,y)?0:0xffffff);
        return image;
    }
    private boolean approve(Object message){
        JOptionPane pane=new JOptionPane(message,JOptionPane.QUESTION_MESSAGE,JOptionPane.YES_NO_OPTION,
                null,null,JOptionPane.NO_OPTION);
        JDialog dialog=pane.createDialog(frame,t("Confirm phone","确认手机"));
        Timer timer=new Timer(45000,e->dialog.dispose());
        timer.setRepeats(false);timer.start();
        try{dialog.setVisible(true);}finally{timer.stop();dialog.dispose();}
        return Integer.valueOf(JOptionPane.YES_OPTION).equals(pane.getValue());
    }
    private void start(){
        stop();
        InterfaceAddress address=(InterfaceAddress)addresses.getSelectedItem();
        if(address==null){idle(t("Connect to Wi-Fi, Ethernet or USB tethering, then refresh","连上局域网或开启 USB 网络共享后刷新"));return;}
        final int id=generation;
        idle(t("Preparing…","准备连接…"));action.setEnabled(false);
        new Thread(()->{
            String result=t("Disconnected","已断开");
            try(Receiver server=new Receiver(address.getAddress(),address.getBroadcast())){
                Pairing p=server.pairing;
                ImageIcon icon=new ImageIcon(qr(p.qr()));
                SwingUtilities.invokeAndWait(()->{
                    if(generation!=id)return;
                    receiver=server;qr.setIcon(icon);qr.setText("");
                    pin.setText(p.pin.substring(0,16).replaceAll("(.{4})(?!$)","$1 "));
                    status.setText(t("Scan with Robotou or enter the address and code","用 Robotou 扫码，或输入上方地址和配对码"));
                    action.setEnabled(true);action.setText(t("Stop pairing","停止配对"));
                    frame.pack();
                });
                if(generation!=id)return;
                server.serve(new Receiver.Window(){
                    public SerialBridge.Port serial(String ip,int code,int baud) throws Exception {
                        var ports=com.fazecast.jSerialComm.SerialPort.getCommPorts();
                        FutureTask<Integer> task=new FutureTask<>(()->{
                            if(generation!=id)return -1;
                            qr.setIcon(null);qr.setText(ip);pin.setText(String.valueOf(code));
                            addresses.setEnabled(false);refresh.setEnabled(false);
                            if(ports.length==0){
                                JOptionPane.showMessageDialog(frame,t("No serial ports found","未找到串口"));
                                return -1;
                            }
                            JComboBox<String> list=new JComboBox<>();
                            for(var p:ports)list.addItem(p.getSystemPortName()+" · "+p.getDescriptivePortName());
                            list.setSelectedIndex(-1);
                            Object[] prompt={t("Allow serial read and write only?","允许读写所选串口吗？"),
                                    ip+"     "+code+"     "+baud+"  8N1",t("Select a port","请选择串口"),list};
                            if(!approve(prompt)||generation!=id||list.getSelectedIndex()<0)return -1;
                            status.setText(t("Serial active · ","串口连接中 · ")+ports[list.getSelectedIndex()].getSystemPortName());
                            pin.setText(baud+"  8N1");action.setText(t("Disconnect","断开连接"));
                            return list.getSelectedIndex();
                        });
                        SwingUtilities.invokeLater(task);
                        int index=task.get();
                        return index<0||generation!=id?null:SerialBridge.local(ports[index],baud);
                    }
                    public boolean confirm(String ip,int code,boolean mirror){
                        FutureTask<Boolean> task=new FutureTask<>(()->{
                            if(generation!=id)return false;
                            if(System.getenv("WAYLAND_DISPLAY")!=null&&System.getProperty("os.name").startsWith("Linux")){
                                JOptionPane.showMessageDialog(frame,t("Use X11 for desktop control","控制桌面请使用 X11"));
                                return false;
                            }
                            addresses.setEnabled(false);refresh.setEnabled(false);
                            qr.setIcon(null);qr.setText(ip);pin.setText(String.valueOf(code));
                            status.setText(t("Confirm only if both codes match","请核对手机与电脑显示的数字"));
                            String request=mirror?t("Share your MAIN SCREEN and allow keyboard and mouse control?\n",
                                    "允许以下设备查看整个主屏幕并控制键盘和鼠标吗？\n"):
                                    t("Allow keyboard and mouse from ","允许以下设备控制键盘和鼠标吗？\n");
                            return approve(request+ip+"\n\n"+t("Check on your phone   ","请核对手机上的数字   ")+code)&&generation==id;
                        });
                        SwingUtilities.invokeLater(task);
                        try{return task.get();}catch(Exception ignored){return false;}
                    }
                    public DesktopFrames.Source share() throws Exception {
                        SwingUtilities.invokeAndWait(()->{
                            if(generation!=id)return;
                            JPanel strip=new JPanel(new FlowLayout(FlowLayout.CENTER,12,5));
                            strip.add(sharing);strip.add(endShare);
                            frame.setMinimumSize(new Dimension(0,0));frame.setContentPane(strip);
                            frame.pack();
                            frame.setLocation(12,12);frame.setAlwaysOnTop(true);frame.toFront();
                        });
                        if(generation!=id)throw new java.io.EOFException();
                        return DesktopFrames.primary();
                    }
                    public Controls.Sink ready() throws Exception {
                        Controls.Sink sink=Controls.localDesktop();
                        SwingUtilities.invokeAndWait(()->{
                            if(generation!=id)return;
                            pin.setText(t("●   CONNECTED","●   已连接"));
                            status.setText(t("Keyboard and mouse active · Close to stop","键鼠控制中 · 关闭窗口即可断开"));
                            action.setText(t("Disconnect","断开连接"));
                            frame.getRootPane().requestFocusInWindow();
                        });
                        return sink;
                    }
                });
            }catch(BindException busy){result=t("Address unavailable or port 48126 busy","地址不可用或端口 48126 被占用");}
            catch(java.io.EOFException closed){/* Phone closed the connection. */}
            catch(LinkageError unavailable){result=t("Serial driver unavailable","串口库不可用");}
            catch(Exception problem){result=t("Check network, device and permissions","请检查网络、设备和权限");}
            String message=result;
            SwingUtilities.invokeLater(()->{if(generation==id){receiver=null;idle(message);}});
        },"robotou-pair").start();
    }
}
