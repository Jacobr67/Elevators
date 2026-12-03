import org.objectweb.asm.*; import org.objectweb.asm.commons.*;
import java.util.*; import java.util.zip.*; import java.io.*; import java.nio.file.*;
/** Unclash in.jar out.jar  -> renames classes whose name equals a package (x/y -> x/y_K) so javac can name both.
 *  Unclash --back dir      -> renames *_K references in compiled classes back to the real names (in place). */
public class Unclash {
  public static void main(String[] a) throws Exception {
    if (a[0].equals("--back")) { back(Paths.get(a[1])); return; }
    Map<String,byte[]> cls=new LinkedHashMap<>(); Set<String> pk=new HashSet<>();
    try (ZipInputStream z=new ZipInputStream(new FileInputStream(a[0]))) { ZipEntry e; while((e=z.getNextEntry())!=null){ if(!e.getName().endsWith(".class")) continue; String n=e.getName().substring(0,e.getName().length()-6); cls.put(n,z.readAllBytes()); for(int i=n.indexOf('/');i>0;i=n.indexOf('/',i+1)) pk.add(n.substring(0,i)); } }
    Map<String,String> map=new HashMap<>(); for(String n:cls.keySet()) if(pk.contains(n)) map.put(n,n+"_K");
    System.err.println("renamed "+map.size()+" clashing classes");
    Remapper r=new SimpleRemapper(map);
    try (ZipOutputStream o=new ZipOutputStream(new FileOutputStream(a[1]))) { for(var en:cls.entrySet()){ ClassReader cr=new ClassReader(en.getValue()); ClassWriter cw=new ClassWriter(0); cr.accept(new ClassRemapper(cw,r),0); o.putNextEntry(new ZipEntry(r.map(en.getKey())==null?en.getKey()+".class":r.map(en.getKey())+".class")); o.write(cw.toByteArray()); o.closeEntry(); } }
  }
  static void back(Path dir) throws IOException {
    Remapper r=new Remapper(){ public String map(String n){ return n.endsWith("_K")&&n.startsWith("net/osaris/")? n.substring(0,n.length()-2):n; } };
    try (var s=Files.walk(dir)) { for (Path p:(Iterable<Path>)s.filter(x->x.toString().endsWith(".class"))::iterator){ ClassReader cr=new ClassReader(Files.readAllBytes(p)); ClassWriter cw=new ClassWriter(0); cr.accept(new ClassRemapper(cw,r),0); Files.write(p,cw.toByteArray()); } }
  }
}
