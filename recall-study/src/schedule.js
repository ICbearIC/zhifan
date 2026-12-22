// Independent of the DOM. Time is local, including the daily reset.
const Schedule = (() => {
  const intervals = [1, 3, 7, 14, 30];
  function day(time = Date.now()) {
    const d = new Date(time);
    return [d.getFullYear(), d.getMonth()+1, d.getDate()].map(n=>String(n).padStart(2,'0')).join('-');
  }
  function advance(time, days) {
    const d = new Date(time);
    d.setDate(d.getDate()+days);
    d.setHours(0,0,0,0);
    return +d;
  }
  function review(previous, rating, time = Date.now()) {
    const ready = !previous || previous.due <= time;
    const stage = rating === 2 ? Math.min(intervals.length, (previous?.stage || 0) + (ready ? 1 : 0)) : 0;
    const due = rating === 0 ? time+10*60000 : rating === 1 ? time+60*60000 :
      stage && !ready ? previous.due : advance(time, intervals[Math.max(0,stage-1)]);
    return {stage,due,rating,time};
  }
  function shuffle(items) {
    const result = [...items];
    for(let i=result.length-1;i>0;i--) {
      const j=Math.floor(Math.random()*(i+1));
      [result[i],result[j]]=[result[j],result[i]];
    }
    return result;
  }
  function group(pool, records, size, first=[], avoid=[], time=Date.now()) {
    const score = item => {
      const record=records[item.id];
      const starter=first.indexOf(item.id);
      if(avoid.includes(item.id)) return 100;
      if(record && record.due<=time) return record.rating;
      if(!record) return starter !== -1 ? 3+starter/(first.length+1) : item.key ? 5 : 6;
      return 7+record.rating;
    };
    const ranked=shuffle(pool).sort((a,b)=>score(a)-score(b));
    const ids=ranked.slice(0,size).map(x=>x.id);
    // Leave room for unseen items when reviews fill the entire set.
    if(size>=3 && ids.length===size && ids.every(id=>records[id]&&records[id].due<=time)){
      const fresh=ranked.find(x=>!records[x.id]&&!avoid.includes(x.id));
      if(fresh)ids[ids.length-1]=fresh.id;
    }
    return round(ids);
  }
  function round(ids){
    return {ids, queue:[...ids], marked:{}, repeated:[], index:0, pick:null, open:false, hint:false};
  }
  function mark(session, rating) {
    const id=session.queue[session.index];
    if (!id) return;
    session.marked[id]=rating;
    // Limit automatic repetitions to one per item in each short set.
    if(rating !== 2 && !session.repeated.includes(id)) {
      session.queue.splice(session.index+3,0,id);
      session.repeated.push(id);
    }
  }
  function next(session) {
    session.index++;
    session.open=false;
    session.hint=false;
    session.pick=null;
    delete session.order;
    delete session.revealed;
  }
  function streak(days, now=Date.now()){
    let i=days[day(now)] ? 0 : 1, n=0;
    while(days[day(advance(now,-i))]) { n++; i++; }
    return n;
  }
  return {day,advance,group,round,mark,next,review,shuffle,streak};
})();
if(typeof module !== 'undefined') module.exports = Schedule;

