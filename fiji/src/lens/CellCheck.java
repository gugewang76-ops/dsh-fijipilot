package lens;

import ij.gui.*;
import ij.process.ImageProcessor;
import java.awt.Rectangle;
import java.io.IOException;
import java.util.*;
import static lens.Segments.check;

/** One model proposal and immutable, image-local edits. The pixel arrays never enter a template or a learner. */
final class CellCheck {
    final int x,y,id;
    final float[] features;
    final int[] missed;
    final boolean pending,rimConflict;
    // Keep the original rank for interface scoring. Review order uses a second estimate.
    final double rank,reviewRank;
    final String reason;
    CellCheck(int x,int y,double[] raw,double rank,int id,int[] footprint,boolean review,String reason){
        this(x,y,raw,rank,id,footprint,review,reason,rank);
    }
    CellCheck(int x,int y,double[] raw,double rank,int id,int[] footprint,boolean review,String reason,double reviewRank){
        this(x,y,raw,rank,id,footprint,review,reason,reviewRank,false);
    }
    CellCheck(int x,int y,double[] raw,double rank,int id,int[] footprint,boolean review,String reason,double reviewRank,boolean conflict){
        rimConflict=conflict;
        this.x=x;this.y=y;this.rank=rank;this.reviewRank=reviewRank;this.id=id;missed=footprint;
        pending=review;features=raw==null?null:ObjectVotes.features(raw);this.reason=reason;
    }
    CellCheck(CellCheck origin,double priority){
        check(origin.id==0&&origin.pending&&origin.missed!=null&&priority>=0&&priority<=1,"查漏顺序无效");
        x=origin.x;y=origin.y;id=0;features=origin.features;rank=origin.rank;reviewRank=priority;
        rimConflict=origin.rimConflict;missed=origin.missed;pending=true;
        reason=(priority>rank?"局部复查提前 · ":"局部复查后移 · ")+origin.reason;
    }
    CellCheck(CellCheck origin,int[] replacement,String note){
        check(origin.id==0&&origin.missed!=null&&replacement.length>=origin.missed.length,"备选轮廓不完整");
        rimConflict=false;x=origin.x;y=origin.y;id=0;features=origin.features;rank=origin.rank;reviewRank=origin.reviewRank;
        pending=origin.pending;missed=replacement;reason=note;
    }
    static final class Edit {
        final CellCheck origin;
        final int choice;
        final int[] pixels;
        final boolean prompted;
        // 1/2 automatic anchor, 3/4 counted comparison, 5/6 omitted comparison, 7/8 box prompt, 9/10 user point(s).
        // Positive odd values mean unchanged, positive even values mean hand-adjusted.
        // Negative values store an explicit choice to keep the pre-draft state
        // (-1 point, -2 automatic anchor, -3 comparison, -4 box). Cancel is no vote.
        final int preset;
        final int spared; // overlap discarded from the box proposal, before any hand edit
        Edit(CellCheck q,int choice,int[] pixels){this(q,choice,pixels,false);}
        Edit(CellCheck q,int choice,int[] pixels,boolean assisted){this(q,choice,pixels,assisted,0);}
        Edit(CellCheck q,int choice,int[] pixels,boolean assisted,int preset){
            this(q,choice,pixels,assisted,preset,0);
        }
        Edit(CellCheck q,int choice,int[] pixels,boolean assisted,int preset,int spared){
            this.origin=q;this.choice=choice;this.pixels=pixels;this.prompted=assisted;this.preset=preset;this.spared=spared;
        }
        String declineSource(){return preset==-4?"粗框试画":preset==-3?"对照轮廓":preset==-2?"疑点试画":"点选预览";}
        String label(){if(preset<0)return (choice==1?"核定原轮廓":"核定不计入")+"（未采用"+declineSource()+"）";if(reallocates())return "纳入并重分核周范围";if(preset>=9)return (preset==9?"采纳点选":"手改点选")+(origin==null?"补入":"轮廓");if(preset>=7)return (preset==7?"采纳粗框试画":"手改粗框试画")+(spared>0?"补入 · 初稿避让邻居 "+spared+" px":"");if(preset>=3)return (preset%2==1?"采纳":"手改")+(preset>=5?"对照备选":"对照轮廓");if(preset!=0)return preset==1?"采纳疑点试画":"手改疑点试画";if(prompted)return origin==null?"点选补入":"点选改画";return origin==null?"手绘补入":choice==2?"改画":choice==0?"排除":"纳入";}
        boolean reallocates(){return origin!=null&&origin.rimConflict&&choice==1;}
        String audit(int w){
            int x=origin==null?pixels[0]%w:origin.x,y=origin==null?pixels[0]/w:origin.y;
            return (origin==null?"add":choice==2?"redraw":choice==0?"exclude":"include")+
                "\tcell\t"+x+"\t"+y+"\t"+(preset<0?"declined_draft":preset>=9?"point_assisted":preset>=7?"box_assisted":preset>=3?"method_comparison":prompted?"point_assisted":origin==null?"manual":"model")+"\t"+label();
        }
    }
    static int[] raster(Analysis a,Roi selection){
        a.checkRoi(selection);
        Rectangle b=selection.getBounds();
        int w=a.gray.getWidth(),h=a.gray.getHeight();
        BitSet active=new BitSet(w*h);
        for(int y=b.y;y<b.y+b.height;y++)for(int x=b.x;x<b.x+b.width;x++)
            if(selection.contains(x,y))active.set(y*w+x);
        int n=active.cardinality();
        check(n>=4&&n<=2000000,"请圈定单个完整的细胞，面积应为 4 至 200 万像素");
        int[] pixels=new int[n];pixels[0]=active.nextSetBit(0);active.clear(pixels[0]);int m=1;
        for(int t=0;t<m;t++){
            int j=pixels[t],x=j%w,y=j/w;
            for(int r=Math.max(0,y-1);r<=Math.min(h-1,y+1);r++)
                for(int c=Math.max(0,x-1);c<=Math.min(w-1,x+1);c++){
                    int k=r*w+c;if(active.get(k)){active.clear(k);pixels[m++]=k;}
                }
        }
        check(m==n,"请一次画一个连通轮廓，分开的区域需分次添加");
        return pixels;
    }
    static CellCheck lookup(Analysis a,int index){
        if(a==null||a.cellOutput==null||a.result==null||index<0||index>=a.result.suspects.size())return null;
        CellCheck item=ReviewPins.cell(a.result.suspects,index);
        if(item!=null)return item;
        Roi roi=a.result.suspects.get(index);
        if(!(roi instanceof PointRoi))return null;
        Rectangle b=roi.getBounds();
        for(CellCheck q:a.cellOutput.checks)if(q.x==b.x&&q.y==b.y)return q;
        return point(a,roi);
    }
    static CellCheck point(Analysis a,Roi click){
        if(!(click instanceof PointRoi)||click.getPolygon().npoints!=1||a.cellOutput==null)return null;
        int x=click.getBounds().x,y=click.getBounds().y;
        if(x<0||y<0||x>=a.gray.getWidth()||y>=a.gray.getHeight())return null;
        int k=y*a.gray.getWidth()+x;
        int id=a.cellOutput.labels[k];
        if(a.cellPlan!=null&&a.cellPlan.compact)for(CellCheck q:a.cellOutput.checks)if(q.x==x&&q.y==y)return q;
        for(CellCheck q:a.cellOutput.checks){
            if(q.id!=0&&q.id==id)return q;
            if(q.id==0&&(id==0||!q.rimConflict)&&q.missed!=null&&Arrays.binarySearch(q.missed,k)>=0)return q;
        }
        return id==0?null:new CellCheck(x,y,null,0,id,null,true,"手工核对");
    }
    static void resume(Analysis a,List<Edit> actions){
        for(Edit old:actions){
            CellCheck q=old.origin;
            if(q!=null){
                CellCheck next=point(a,new PointRoi(q.x,q.y));
                check(next!=null&&next.id==q.id&&next.rimConflict==q.rimConflict&&Arrays.equals(q.features,next.features)&&Arrays.equals(q.missed,next.missed),
                    "重读后的细胞边界已变，不能复用本图复核记录");
                q=next;
            }
            a.cellEdits.add(new Edit(q,old.choice,old.pixels,old.prompted,old.preset,old.spared));
        }
    }
    /** A manual contour can cover an omitted proposal. It is not an automatic vote.
     * Remove duplicate pins but retain any partly covered proposal for redrawing. */
    private static boolean covered(CellCheck q,ImageProcessor ids){
        if(q==null||q.id!=0||q.missed==null||q.rimConflict)return false;
        int n=0;
        for(int k:q.missed)if(ids.getf(k)>0&&++n*2>=q.missed.length)return true;
        return false;
    }
    static void edit(Analysis a,CellCheck q,int choice,Roi selection){
        edit(a,q,choice,selection,false);
    }
    static void edit(Analysis a,CellCheck q,int choice,Roi selection,boolean prompted){edit(a,q,choice,selection,prompted,null);}
    static void edit(Analysis a,CellCheck q,int choice,Roi selection,boolean prompted,Roi draft){
        edit(a,q,choice,selection,prompted,draft,0);
    }
    static void edit(Analysis a,CellCheck q,int choice,Roi selection,boolean prompted,Roi draft,int contrast){
        edit(a,q,choice,selection,prompted,draft,contrast,0,null);
    }
    static void rejectDraft(Analysis a,CellCheck q,int source){
        check(source>=-4&&source<0&&q!=null&&q.features!=null,"缺少可核定的原候选");
        edit(a,q,q.id>0?1:0,null,false,null,0,source,null);
    }
    static void admitBeside(Analysis a,CellCheck q,Roi selection,Roi draft,BoxContour.Fringe fringe){
        check(fringe!=null&&(q==null||q.id==0),"仅允许补入未计数轮廓");
        edit(a,q,q==null?3:2,selection,true,draft,3,0,fringe);
    }
    private static void edit(Analysis a,CellCheck q,int choice,Roi selection,boolean prompted,Roi draft,int contrast,int declined,BoxContour.Fringe fringe){
        check(contrast>=0&&contrast<=4&&(contrast==0||draft!=null),"无效的对照来源");
        check(!prompted||choice>=2,"点选仅用于人工轮廓确认");
        check(a.cellPlan!=null&&a.cellOutput!=null,"请先进行核引导整细胞分析");
        check(a.instanceEdits.isEmpty()&&a.kept.isEmpty(),"已有分合或保留记录。请先撤销这些编辑，再修改单个细胞");
        check("0".equals(a.result.summary.getOrDefault("learnedMerges","0"))&&
            "0".equals(a.result.summary.getOrDefault("learnedSplits","0")),"请先撤销分合模型预览，再修改单个细胞");
        check(choice>=0&&choice<=3,"无效的复核决定");
        if(choice==3)q=null;
        else{
            check(q!=null&&(a.cellOutput.checks.contains(q)||q.features==null&&q.id>0&&a.cellOutput.labels[q.y*a.gray.getWidth()+q.x]==q.id),"请用「下个疑点」定位，或在原候选内单击一点");
            check(!covered(q,a.result.instances.getProcessor()),"此处已被手绘轮廓覆盖。如需改动，请先撤销手绘，或用手绘补入单独的邻近细胞");
            for(Edit op:a.cellEdits)check(op.origin!=q&&(q.id==0||op.origin==null||op.origin.id!=q.id),"此处已处理，请撤销后重新修改");
        }
        int[] pixels=choice>=2?raster(a,selection):choice==1&&q.id==0?(q.rimConflict?RimReview.region(a,q):q.missed):null;
        if(choice==2){
            boolean overlaps=false;
            for(int k:pixels)if(q.id>0?a.cellOutput.labels[k]==q.id:Arrays.binarySearch(q.missed,k)>=0){overlaps=true;break;}
            check(overlaps,"改画轮廓需要覆盖当前候选的一部分。新增对象请用「手绘补入」");
        }
        int preset=declined;
        if(draft!=null){
            check(prompted&&(q!=null&&choice==2||contrast>0&&choice==3),"试画必须对应单个原候选");
            int[] original=raster(a,draft);
            preset=2*contrast+(Arrays.equals(original,pixels)?1:2);
            if(contrast>0){
                PixelGuard.check(a);
                if(contrast==3&&q!=null)BoxContour.checkCoverage(a,q.id,pixels);
                if(q!=null&&q.id>0&&a.survey!=null){
                    int number=(int)a.result.instances.getProcessor().getf(q.y*a.gray.getWidth()+q.x);
                    check(number>0&&!a.survey.checks.contains(number),"对象核定状态已变化，请清除预览并重新核对");
                }
                BitSet changed=new BitSet(a.cellOutput.labels.length);
                for(int k:pixels)changed.set(k);
                for(Edit e:a.cellEdits)if(e.origin!=null){
                    if(e.origin.id==0){
                        for(int k:e.origin.missed)check(!changed.get(k),"试画轮廓涉及已经处理的备选，请先撤销或调整边界");
                    }else for(int k:pixels)check(a.cellOutput.labels[k]!=e.origin.id,"试画轮廓涉及其他已复核对象，请调整边界");
                }
            }
        }
        if(fringe!=null){
            fringe.verify(a);
            BitSet occupied=new BitSet(a.cellOutput.labels.length);
            for(int p:pixels){
                check(a.cellOutput.labels[p]==0&&a.result.instances.getProcessor().getf(p)==0,
                    "选区覆盖已计入对象，未补入。请避开已有轮廓");
                occupied.set(p);
            }
            for(CellCheck other:a.cellOutput.checks)if(other!=q&&other.id==0&&other.missed!=null){
                int overlap=0;
                for(int p:other.missed)if(occupied.get(p))overlap++;
                check(overlap*2L<Math.min(pixels.length,other.missed.length),
                    "改画后同时涉及另一处漏检备选，请分别核对");
            }
        }
        Edit op=new Edit(q,choice,pixels,prompted,preset,fringe==null?0:fringe.blocked.length);
        // Preflight the complete transaction while the old result and undo history are intact.
        List<Edit> trial=new ArrayList<>(a.cellEdits);trial.add(op);
        labels(a.cellOutput,trial);
        a.saveUndo();a.cellEdits.add(op);
        try{a.compute();}catch(RuntimeException e){a.undo();throw e;}
        a.events.add("单细胞复核 · "+op.label()+" · "+(q==null?selection.getBounds():"("+q.x+","+q.y+")")+" · 仅本图");
    }
    static int[] labels(SeedCells.Output out,List<Edit> changes){
        int[] ids=out.labels.clone();
        if(changes.isEmpty())return ids;
        int next=0;for(int id:ids)next=Math.max(next,id);
        BitSet remove=new BitSet();
        for(Edit op:changes)if(op.origin!=null&&op.origin.id>0&&op.choice!=1)remove.set(op.origin.id);
        for(int i=0;i<ids.length;i++)if(remove.get(ids[i]))ids[i]=0;
        BitSet locked=new BitSet();
        int automatic=next;
        for(Edit op:changes){
            if(op.choice==1&&op.origin.id>0)locked.set(op.origin.id);
            if(op.pixels==null)continue;
            next++;
            for(int k:op.pixels){
                check(k>=0&&k<ids.length,"新轮廓超出图片");
                if(ids[k]!=0){
                    if(op.reallocates())check(ids[k]<=automatic&&!locked.get(ids[k])&&!out.nuclearCore.get(k),
                        "会覆盖已核定的对象或手动轮廓，未改变结果。请先撤销相邻核定，或手绘互不重叠的轮廓");
                    else check(false,"新轮廓与其他细胞重叠，请缩小范围或先处理相邻对象");
                }
                ids[k]=next;
            }
        }
        return ids;
    }
    // Compare candidates within each pool. A confidence of 0.3 on an omitted
    // candidate cannot be compared to a 0.3 error score on a counted one.
    // Keep a place for possible misses even with a very long queue of cells.
    static ArrayList<CellCheck> interleave(List<CellCheck> byPriority){
        ArrayList<CellCheck> cells=new ArrayList<>(),misses=new ArrayList<>(),out=new ArrayList<>();
        for(CellCheck c:byPriority)(c.id==0?misses:cells).add(c);
        int i=0,j=0;
        while(i<cells.size()||j<misses.size()){
            boolean rescue=(out.size()%4==2)&&j<misses.size();
            out.add((i==cells.size()||rescue)?misses.get(j++):cells.get(i++));
        }
        return out;
    }
    private static double initial(CellCheck c,BitSet moved){
        return moved.get(c.id)?2.0:c.id==0?c.reviewRank:1.-c.reviewRank;
    }
    /** Retain the initial review positions reserved for omissions, even
     * if a preference substantially raises a group of counted objects.
     * Within each stream order can change, and first-only navigation skips
     * non-first objects. New flags do not displace the other stream. */
    static ArrayList<CellCheck> byStream(List<CellCheck> input,Map<CellCheck,Double> scores,BitSet moved,Set<CellCheck> first){
        ArrayList<CellCheck> base=new ArrayList<>(),ranked=new ArrayList<>(input);
        for(CellCheck q:input)if(q.pending||moved.get(q.id))base.add(q);
        base.sort((a,b)->Double.compare(initial(b,moved),initial(a,moved)));
        base=interleave(base);
        base.sort(Comparator.comparingInt(q->initial(q,moved)>=.30?0:1));
        ranked.sort(Comparator.<CellCheck>comparingInt(q->first.contains(q)?0:1).thenComparing((a,b)->Double.compare(scores.get(b),scores.get(a))));
        Deque<CellCheck> kept=new ArrayDeque<>(),miss=new ArrayDeque<>();
        for(CellCheck q:ranked)(q.id==0?miss:kept).add(q);
        ArrayList<CellCheck> result=new ArrayList<>(ranked.size());
        for(CellCheck slot:base)result.add((slot.id==0?miss:kept).removeFirst());
        result.addAll(kept);result.addAll(miss);
        return result;
    }
    static void mark(Analysis a,Result r){
        SeedCells.Output output=a.cellOutput;
        if(output.checks.isEmpty()&&a.cellEdits.isEmpty())return;
        Set<CellCheck> done=new HashSet<>();
        for(Edit e:a.cellEdits)if(e.origin!=null)done.add(e.origin);
        ObjectVotes votes=new ObjectVotes();
        if(a.instanceModel!=null)try{votes=InstanceLearner.forField(a.instanceModel.data,a).objects;}
        catch(IOException err){throw new IllegalArgumentException("无法读取个人复核经验",err);}
        ImageProcessor ids=r.instances.getProcessor();
        for(Map<String,String> row:r.rows)row.put("cellReview","ungraded");
        Map<CellCheck,Double> priority=new HashMap<>();
        Set<CellCheck> raised=new HashSet<>();
        ArrayList<CellCheck> queue=new ArrayList<>();
        int open=0,unassigned=0,coveredByHand=0,affected=0;
        BitSet moved=RimReview.shifted(a,r);
        for(CellCheck q:output.checks){
            double adjustment=votes.adjustment(q);
            boolean flag=q.pending||moved.get(q.id)||adjustment>ObjectVotes.NOTICE;
            // Build the full order before removing completed items. Otherwise
            // the first omission can move back on every click and never surface.
            if(flag){
                if(adjustment>ObjectVotes.NOTICE)raised.add(q);
                priority.put(q,moved.get(q.id)?2.0:(q.id==0?q.reviewRank:1-q.reviewRank)+adjustment);
                queue.add(q);
            }
            if(done.contains(q))continue;
            if(!a.cellEdits.isEmpty()&&covered(q,ids)){coveredByHand++;done.add(q);continue;}
            if(q.id>0){
                int id=(int)ids.getf(q.x,q.y);
                if(id>0)r.rows.get(id-1).put("cellReview",flag?"review":a.cellPlan!=null&&a.cellPlan.compact?"ungraded":"higher_support");
            }
            if(flag){if(q.id==0)unassigned++;else open++;if(Math.abs(adjustment)>1e-6)affected++;}
        }
        if(!done.isEmpty())r.suspects.removeIf(zone->{
            if(!(zone instanceof PointRoi))return false;
            Rectangle b=zone.getBounds();
            int k=b.y*a.gray.getWidth()+b.x;
            if(k<0||k>=output.labels.length)return false;
            for(CellCheck c:done)if(output.labels[k]>0&&output.labels[k]==c.id)return true;
            return false;
        });
        for(Edit op:a.cellEdits)if(op.choice!=0){
            int i=op.pixels!=null?op.pixels[0]:op.origin.y*a.gray.getWidth()+op.origin.x;
            int id=(int)ids.getf(i);
            if(id>0)r.rows.get(id-1).put("cellReview",op.preset>=9?"point_assisted":op.preset>=7?"box_assisted":op.preset>=3?"method_comparison":op.prompted?"point_assisted":op.choice>=2?"manual_outline":"user_included");
        }
        boolean separate=ScaleOrder.grouped(output.summary.get("seedAlgorithm"));
        Set<CellCheck> first=separate?new HashSet<>():null;
        if(separate)for(CellCheck q:queue)if(initial(q,moved)>=.30||priority.get(q)>=.30||raised.contains(q))first.add(q);
        if(separate&&votes.active()){
            queue=byStream(queue,priority,moved,first);
        }else{
            queue.sort((x,y)->Double.compare(priority.get(y),priority.get(x)));
            queue=interleave(queue);
            if(separate)queue.sort(Comparator.comparingInt(q->first.contains(q)?0:1));
        }
        queue.removeAll(done);
        ReviewPins.install(r,queue,raised,first);
        if(r.suspects.size()>ReviewPins.PAGE)r.warnings.add("疑点分组显示，每组最多 150 处。下个疑点可翻组，完整列表见 review.tsv");
        if(coveredByHand>0){
            r.summary.put("coveredByHand",""+coveredByHand);
            r.warnings.add("手绘已覆盖 "+coveredByHand+" 处可能漏检，已收起重复标记，未据此学习。请核对邻近细胞");
        }
        r.summary.put("pendingCells",""+open);
        r.summary.put("possibleMisses",""+unassigned);
        r.summary.put("cellDecisions",""+a.cellEdits.size());
        int prompts=0;for(Edit e:a.cellEdits)if(e.prompted&&(e.preset<7||e.preset>=9))prompts++;
        if(prompts>0)r.summary.put("pointAssisted",""+prompts);
        int accepted=0,redrawn=0;
        for(Edit e:a.cellEdits){if(e.preset==9)accepted++;if(e.preset==10)redrawn++;}
        if(accepted+redrawn>0){
            r.summary.put("clickAccepted",""+accepted);
            r.summary.put("clickAdjusted",""+redrawn);
        }
        int compared=0,modified=0;
        int declined=0;
        for(Edit e:a.cellEdits)if(e.preset<0)declined++;
        if(declined>0)r.summary.put("draftDeclined",""+declined);
        int boxAccepted=0,boxChanged=0;
        for(Edit e:a.cellEdits){if(e.preset==7)boxAccepted++;if(e.preset==8)boxChanged++;}
        if(boxAccepted+boxChanged>0){
            r.summary.put("boxAccepted",""+boxAccepted);
            r.summary.put("boxAdjusted",""+boxChanged);
            int beside=0;long spared=0;
            for(Edit e:a.cellEdits)if(e.spared>0){beside++;spared+=e.spared;}
            if(beside>0){
                r.summary.put("boxBeside",""+beside);
                r.summary.put("boxAvoidedPixels",""+spared);
            }
        }
        for(Edit e:a.cellEdits)if(e.preset>=3&&e.preset<=6){if(e.preset%2==1)compared++;else modified++;}
        if(compared+modified>0){
            r.summary.put("comparisonAccepted",""+compared);
            r.summary.put("comparisonAdjusted",""+modified);
        }
        int applied=0,adjusted=0;
        for(Edit e:a.cellEdits){if(e.preset==1)applied++;if(e.preset==2)adjusted++;}
        if(applied+adjusted>0){
            r.summary.put("anchorAccepted",""+applied);
            r.summary.put("anchorAdjusted",""+adjusted);
        }
        r.summary.put("cellPriority",affected>0?"personal":"initial");
        if(votes.active()){
            r.summary.put("cellOrderPolicy",votes.policy());
            r.summary.put("cellOrderMatched",""+affected);
        }
    }
}
