package com.fuzstar.pass;
import java.nio.file.*;
import java.nio.channels.*;
import java.awt.*;
import javax.swing.*;
public class Bootstrap {
 public static void main(String[] args)throws Exception{
  String host=Server.host;
  if(!host.equals("localhost:3009")&&!host.equals("pass.fuzstar.com"))throw new SecurityException();
  Files.createDirectories(Server.dir);
  Path f=Server.dir.resolve(host.startsWith("localhost")?"local-users.json":"users.json");
  try(FileChannel c=FileChannel.open(Server.dir.resolve("lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE); FileLock l=c.tryLock()){
   if(l==null||Files.exists(f)){
    JOptionPane.showMessageDialog(null,"此环境已有管理员或初始化正在进行。不能重复签发。");return;
   }
   if(JOptionPane.showConfirmDialog(null,"为 "+host+" 首次签发最高管理员一次性私钥？\n请在私人环境操作，24 小时内激活。","星绒通行证",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
   Gate g=new Gate("https://"+host,f);
   JTextArea area=new JTextArea(g.issue("最高管理员","ROOT"),9,44);
   area.setLineWrap(true);area.setEditable(false);
   JPanel wrap=new JPanel(new BorderLayout(8,8));
   wrap.add(new JLabel("仅此一次显示。请妥善保存并用星绒通行证激活，随后清空剪贴板。"),BorderLayout.NORTH);
   wrap.add(new JScrollPane(area),BorderLayout.CENTER);
   JButton copy=new JButton("复制一次性私钥");copy.addActionListener(e->{area.selectAll();area.copy();copy.setText("已复制");});
   wrap.add(copy,BorderLayout.SOUTH);
   JOptionPane.showMessageDialog(null,wrap,"PyAdmin · "+host,JOptionPane.INFORMATION_MESSAGE);
   area.setText("");
  }
  System.exit(0);
 }
}
