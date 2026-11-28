import com.shabeebsara.plinth.geom.*;
import com.shabeebsara.plinth.model.*;
import com.shabeebsara.plinth.edit.*;
import com.shabeebsara.plinth.io.*;
import java.util.*;
import java.io.*;

public class IoTest {
    static void check(boolean c, String m) { if (!c) throw new AssertionError(m); System.out.println("ok " + m); }
    public static void main(String[] x) throws Exception {
        Scene s = new Scene(); Mesh rm = s.root.mesh;
        Vec3 a=new Vec3(0,0,0),b=new Vec3(4,0,0),c=new Vec3(4,3,0),d=new Vec3(0,3,0);
        Face f = FaceBuilder.imprint(rm, Plane.GROUND, Arrays.asList(rm.edge(a,b),rm.edge(b,c),rm.edge(c,d),rm.edge(d,a)), Vec3.Z).get(0);
        Material red = s.material("Brick", 0xffaa4433);
        f.material = red;
        Ops.pushPull(rm, f, 2.5);
        List<Object> sel = new ArrayList<>(rm.faces); sel.addAll(rm.edges);
        Instance inst = Ops.makeGroup(s, s.root, sel, true, "Box");
        Ops.duplicate(s, s.root, Collections.singletonList((Object)inst), Mat4.translation(new Vec3(6,0,0)).mul(Mat4.rotation(Vec3.Z, 0.3)));
        // save/load
        ByteArrayOutputStream bo = new ByteArrayOutputStream(); SceneIO.save(s, bo);
        Scene s2 = SceneIO.load(new ByteArrayInputStream(bo.toByteArray()));
        check(s2.root.children.size()==2 && s2.defs.size()==1 && s2.countFaces()==12, "save/load");
        // DAE roundtrip
        bo = new ByteArrayOutputStream(); DaeExporter.export(s, bo);
        new FileOutputStream("/tmp/ct/test.dae").write(bo.toByteArray());
        Scene s3 = new Scene();
        Instance imp = DaeImporter.importInto(s3, s3.root, new ByteArrayInputStream(bo.toByteArray()), "imp");
        System.out.println("dae defs " + s3.defs.size() + " faces " + s3.countFaces());
        check(s3.countFaces()==12, "dae faces back after coplanar merge");
        double[] bb = s3.bounds(); System.out.println(Arrays.toString(bb));
        // OBJ / STL
        bo = new ByteArrayOutputStream(); ByteArrayOutputStream mo = new ByteArrayOutputStream();
        MeshFormats.exportObj(s, bo, mo, "m.mtl");
        Scene s4 = new Scene(); MeshFormats.importObj(s4, s4.root, new ByteArrayInputStream(bo.toByteArray()), "obj", 1);
        check(s4.countFaces()==12, "obj roundtrip " + s4.countFaces());
        bo = new ByteArrayOutputStream(); MeshFormats.exportStl(s, bo);
        Scene s5 = new Scene(); MeshFormats.importStl(s5, s5.root, new ByteArrayInputStream(bo.toByteArray()), "stl", 1);
        check(s5.countFaces()==12, "stl roundtrip merged " + s5.countFaces());
        // DXF export/import
        bo = new ByteArrayOutputStream(); DxfIO.export(s, bo);
        Scene s6 = new Scene();
        DxfIO.Options o = new DxfIO.Options(); o.makeFaces=false;
        DxfIO.importDxf(s6, s6.root, DxfIO.readPairs(new ByteArrayInputStream(bo.toByteArray())), "dxf", o);
        System.out.println("dxf faces " + s6.countFaces() + " bounds " + Arrays.toString(s6.bounds()));
        // plan DXF: room 5000x4000 mm walls 200 thick using LINEs + a door arc
        StringBuilder p = new StringBuilder("0\nSECTION\n2\nHEADER\n9\n$INSUNITS\n70\n4\n0\nENDSEC\n0\nSECTION\n2\nENTITIES\n");
        double[][] L = {{0,0,5000,0},{5000,0,5000,4000},{5000,4000,0,4000},{0,4000,0,0},
                        {200,200,4800,200},{4800,200,4800,3800},{4800,3800,200,3800},{200,3800,200,200}};
        for (double[] l: L) p.append("0\nLINE\n8\nWALL\n10\n"+l[0]+"\n20\n"+l[1]+"\n30\n0\n11\n"+l[2]+"\n21\n"+l[3]+"\n31\n0\n");
        p.append("0\nLWPOLYLINE\n8\nFURN\n90\n4\n70\n1\n10\n1000\n20\n1000\n10\n2000\n20\n1000\n10\n2000\n20\n2000\n42\n0.4\n10\n1000\n20\n2000\n");
        p.append("0\nCIRCLE\n8\nFURN\n10\n3000\n20\n3000\n30\n0\n40\n300\n");
        p.append("0\nENDSEC\n0\nEOF\n");
        Scene s7 = new Scene();
        DxfIO.importDxf(s7, s7.root, DxfIO.readPairs(new ByteArrayInputStream(p.toString().getBytes())), "plan", new DxfIO.Options());
        Instance planI = s7.root.children.get(0);
        for (Instance li : planI.def.children) System.out.println("layer " + li.name + " faces " + li.def.mesh.faces.size() + " edges " + li.def.mesh.edges.size() + " tag " + li.tag.name);
        Mesh wall = planI.def.children.get(0).def.mesh;
        check(wall.faces.size()==2, "wall ring faces (ring + inner floor)");
        Face ring=null; for (Face q: wall.faces) if (!q.holes.isEmpty()) ring=q;
        check(ring!=null && Math.abs(ring.area()-(20-4.6*3.6))<1e-6, "ring area " + (ring==null?0:ring.area()));
        Ops.pushPull(wall, ring, 3.0);
        System.out.println("walls extruded faces " + wall.faces.size());
        System.out.println("ALL OK");
    }
}
