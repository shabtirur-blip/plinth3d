import com.shabeebsara.plinth.geom.*;
import com.shabeebsara.plinth.model.*;
import com.shabeebsara.plinth.edit.*;
import java.util.*;

public class OpsTest {
    static void check(boolean c, String m) { if (!c) throw new AssertionError(m); System.out.println("ok " + m); }
    static double vol(Mesh m) { // signed volume via divergence
        double v=0; for (Face f: m.faces){ int[] t=f.triangles(); List<Vertex> tv=f.triVerts();
          for(int i=0;i<t.length;i+=3){Vec3 a=tv.get(t[i]).p,b=tv.get(t[i+1]).p,c=tv.get(t[i+2]).p; v+=a.dot(b.cross(c))/6;} } return v; }
    public static void main(String[] x) {
        Mesh m = new Mesh();
        Vec3 a=new Vec3(0,0,0),b=new Vec3(4,0,0),c=new Vec3(4,0.2,0),d=new Vec3(0,0.2,0);
        List<Edge> es = Arrays.asList(m.edge(a,b),m.edge(b,c),m.edge(c,d),m.edge(d,a));
        Face f = FaceBuilder.imprint(m, Plane.GROUND, es, Vec3.Z).get(0);
        Face top = Ops.pushPull(m, f, 3.0);
        check(m.faces.size()==6, "box 6 faces");
        check(Math.abs(vol(m)-2.4)<1e-6, "box volume outward " + vol(m));
        Ops.pushPull(m, top, 0.5);
        check(m.faces.size()==6 && Math.abs(vol(m)-2.8)<1e-6, "stretch " + vol(m));
        // find front face y=0
        Face front=null; for (Face q: m.faces) if (q.normal().y < -0.9) front=q;
        Plane fp = front.plane();
        Vec3 p1=new Vec3(1,0,1),p2=new Vec3(2,0,1),p3=new Vec3(2,0,2),p4=new Vec3(1,0,2);
        List<Edge> w = Arrays.asList(m.edge(p1,p2),m.edge(p2,p3),m.edge(p3,p4),m.edge(p4,p1));
        List<Face> nf = FaceBuilder.imprint(m, fp, w, front.normal());
        check(m.faces.size()==7, "window rect on wall " + m.faces.size());
        Face win=null; for (Face q: nf) if (q.holes.isEmpty() && Math.abs(q.area()-1)<1e-6) win=q;
        check(win!=null && win.normal().y < -0.9, "window face oriented");
        Face r = Ops.pushPull(m, win, -0.2);
        check(r==null, "cut through");
        int holes=0; for (Face q:m.faces) holes+=q.holes.size();
        check(holes==2, "two holes (front/back) " + holes + " faces " + m.faces.size());
        check(Math.abs(vol(m)-(2.8-0.2))<1e-6, "volume with opening " + vol(m));
        // erase edge heal: split top and erase
        Face t2=null; for (Face q: m.faces) if (q.normal().z>0.9 && q.centroid().z>3) t2=q;
        Plane tp=t2.plane();
        Edge cut = m.edge(new Vec3(2,0,3.5), new Vec3(2,0.2,3.5));
        FaceBuilder.imprint(m, tp, Collections.singletonList(cut), Vec3.Z);
        int nfc = m.faces.size();
        Ops.eraseEdges(m, Collections.singletonList(m.findVertex(new Vec3(2,0,3.5),1e-6).edgeTo(m.findVertex(new Vec3(2,0.2,3.5),1e-6))));
        check(m.faces.size()==nfc-1, "heal after erase " + m.faces.size());
        // group
        Scene s = new Scene(); Mesh rm = s.root.mesh;
        List<Edge> e2 = Arrays.asList(rm.edge(a,b),rm.edge(b,c),rm.edge(c,d),rm.edge(d,a));
        Face g = FaceBuilder.imprint(rm, Plane.GROUND, e2, Vec3.Z).get(0);
        Ops.pushPull(rm, g, 1);
        List<Object> sel = new ArrayList<>(rm.faces); sel.addAll(rm.edges);
        Instance inst = Ops.makeGroup(s, s.root, sel, true, "Wall");
        check(rm.faces.isEmpty() && rm.edges.isEmpty() && inst.def.mesh.faces.size()==6, "make component");
        Ops.duplicate(s, s.root, Collections.singletonList((Object)inst), Mat4.translation(new Vec3(5,0,0)));
        check(s.root.children.size()==2 && s.defs.size()==1, "copy shares def");
        Ops.explode(s, s.root, inst);
        check(rm.faces.size()==6, "explode");
        System.out.println("ALL OK");
    }
}
