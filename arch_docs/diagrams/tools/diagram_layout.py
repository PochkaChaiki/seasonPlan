"""Orthogonal documentation geometry. No application code or diagram tests."""
import heapq

def route_activity(d, edge_factory):
    nodes={n.get('id'):n for n in d.findall('node')}
    boxes={k:tuple(int(n.get(a)) for a in ['x','y','w','h']) for k,n in nodes.items()}
    obstacles=[(x-8,y-8,x+w+8,y+h+8) for x,y,w,h in boxes.values()]
    def free(a,b):
        for x,y,r,bot in obstacles:
            if a[0]==b[0] and x<a[0]<r and max(min(a[1],b[1]),y)<min(max(a[1],b[1]),bot):return False
            if a[1]==b[1] and y<a[1]<bot and max(min(a[0],b[0]),x)<min(max(a[0],b[0]),r):return False
        return True
    for e in d.findall('edge'):
        a=boxes[e.get('from_')];b=boxes[e.get('to')];x,y,w,h=a;tx,ty,tw,th=b
        if ty>=y+h:
            start=(x+w//2,y+h);s=(start[0],start[1]+25);end=(tx+tw//2,ty);t=(end[0],end[1]-25)
        else:
            start=(x+w,y+h//2);s=(start[0]+25,start[1]);end=(tx+tw,ty+th//2);t=(end[0]+25,end[1])
        xs=sorted(set([s[0],t[0]]+[v for bx,by,bw,bh in boxes.values() for v in [bx-30,bx+bw+30]]))
        ys=sorted(set([s[1],t[1]]+[v for bx,by,bw,bh in boxes.values() for v in [by-30,by+bh+30]]))
        xi={v:i for i,v in enumerate(xs)};yi={v:i for i,v in enumerate(ys)}
        initial=(s[0],s[1],0);queue=[(0,0,initial)];cost={initial:0};prev={};finish=None
        while queue:
            _,g,state=heapq.heappop(queue);cx,cy,direction=state
            if g!=cost[state]:continue
            if (cx,cy)==t:finish=state;break
            ix,iy=xi[cx],yi[cy]
            neighbors=[]
            if ix:neighbors.append((xs[ix-1],cy,1))
            if ix+1<len(xs):neighbors.append((xs[ix+1],cy,1))
            if iy:neighbors.append((cx,ys[iy-1],2))
            if iy+1<len(ys):neighbors.append((cx,ys[iy+1],2))
            for nx,ny,nd in neighbors:
                if not free((cx,cy),(nx,ny)):continue
                ng=g+abs(nx-cx)+abs(ny-cy)+(35 if direction and direction!=nd else 0);ns=(nx,ny,nd)
                if ng<cost.get(ns,10**12):
                    cost[ns]=ng;prev[ns]=state;heapq.heappush(queue,(ng+abs(t[0]-nx)+abs(t[1]-ny),ng,ns))
        if finish is None:raise ValueError('No obstacle-free route '+e.get('id'))
        pts=[];cursor=finish
        while cursor!=initial:pts.append(cursor[:2]);cursor=prev[cursor]
        pts=[start,s]+list(reversed(pts))+[end]
        simple=[]
        for pt in pts:
            if simple and pt==simple[-1]:continue
            while len(simple)>1 and (simple[-2][0]==simple[-1][0]==pt[0] or simple[-2][1]==simple[-1][1]==pt[1]):simple.pop()
            simple.append(pt)
        e.set('points',';'.join(f'{x},{y}' for x,y in simple))
