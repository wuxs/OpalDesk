// Conceptual workspace illustration, deliberately separate from real-device captures.
export function makeWorkspaceCanvas(mode, light, lang, options = {}) {
  const c = document.createElement('canvas');
  c.width = 1440; c.height = 902;
  const g = c.getContext('2d');
  const en = lang === 'en';
  const active = options.active || 0;
  const names = en ? ['Notes','Projects','Browser','Settings'] : ['笔记','项目','浏览器','设置'];
  const accents = ['#739de5','#a193cf','#75b6ad','#d8b174'];
  const hits = [];
  const hit = (x,y,w,h,action,value) => hits.push({x,y,w,h,action,value});
  c.opalHits = hits;
  const text = (value, x, y, size, color, weight = 500) => {
    g.font = `${weight} ${size}px -apple-system, BlinkMacSystemFont, "PingFang SC", sans-serif`;
    g.fillStyle = color; g.fillText(value, x, y);
  };
  function box(x,y,w,h,r,fill,stroke) {
    g.beginPath(); g.roundRect(x,y,w,h,r); g.fillStyle=fill; g.fill();
    if (stroke) { g.strokeStyle=stroke; g.lineWidth=1.6; g.stroke(); }
  }
  const bg = g.createLinearGradient(0,0,1440,902);
  bg.addColorStop(0, light ? '#dceafa' : '#17213e');
  bg.addColorStop(.53, light ? '#c9c7ee' : '#3d426f');
  bg.addColorStop(1, light ? '#9ccac9' : '#1b4556');
  g.fillStyle=bg; g.fillRect(0,0,1440,902);
  const glow = g.createRadialGradient(1040,180,0,1040,180,650);
  glow.addColorStop(0, light ? '#ffffff99' : '#9aa1ea44'); glow.addColorStop(1,'#ffffff00');
  g.fillStyle=glow; g.fillRect(0,0,1440,902);
  const ink=light?'#23314a':'#ebf0fc', muted=light?'#62738b':'#a8b6d1';
  const paper=light?'#f7f9fdf5':'#202a3ff5', hair=light?'#d8e1ef':'#40506b';
  box(0,0,1440,48,0, light?'#ffffff76':'#10182c90');
  text('OpalDesk',24,31,23,ink,700);
  text(en?'Workspace':'工作区',151,31,20,muted);
  text('09:41',1326,31,20,ink,600);
  function windowCard(x,y,w,h,title,kind,small=false) {
    g.save(); g.shadowColor='#0c13284d'; g.shadowBlur=small?9:26; g.shadowOffsetY=small?4:12;
    box(x,y,w,h,small?11:19,paper); g.restore();
    box(x,y,w,h,small?11:19,paper,hair);
    const bar=small?17:46;
    const radius=small?3:6;
    ['#f07975','#e6be63','#68c99b'].forEach((v,i)=>{g.beginPath();g.arc(x+bar*.5+i*(small?8:18),y+bar*.5,radius,0,Math.PI*2);g.fillStyle=v;g.fill()});
    if(small) {
      for(let i=0;i<3;i++) box(x+13,y+32+i*19,(w-26)*[.8,.52,.72][i],5,3,hair);
      return;
    }
    text(title,x+84,y+30,19,ink,650);
    g.fillStyle=hair;g.fillRect(x,y+bar,w,1);
    if(kind==='notes'){
      text(en?'Workspace notes':'工作笔记',x+30,y+100,Math.min(36,w*.075),ink,700);
      for(let i=0;i<7;i++) box(x+30,y+140+i*33,(w-60)*[.88,.72,.94,.56,.82,.66,.9][i],10,5,hair);
      box(x+30,y+h-86,Math.min(w-60,205),40,12,light?'#dbeaff':'#3a5176');
      text(en?'Task group':'任务组',x+43,y+h-59,18,ink,600);
    }else if(kind==='settings'){
      text(en?'Appearance':'外观与个性化',x+30,y+102,32,ink,700);
      for(let i=0;i<3;i++){
        const yy=y+143+i*86;
        box(x+28,yy,w-56,66,13,light?'#e6edf8':'#303d55');
        text((en?['Theme','Window layout','Dock']:['主题','窗口布局','Dock'])[i],x+45,yy+40,22,ink);
        box(x+w-103,yy+18,50,30,15,i===0?'#78a7e9':hair);
        box(x+w-(i===0?78:101),yy+20,26,26,13,'#fff');
      }
    }else if(kind==='browser'){
      box(x+28,y+66,w-56,43,14,hair);
      text('opaldesk · workspace',x+46,y+94,20,ink);
      text(en?'A space for every task':'让每个任务各得其所',x+30,y+170,Math.min(34,w*.06),ink,700);
      for(let i=0;i<3;i++) box(x+30,y+206+i*91,w-60,70,12,light?'#e6edf8':'#303d55');
    }else{
      text(en?'Projects':'项目概览',x+28,y+94,29,ink,700);
      for(let i=0;i<3;i++){
        const yy=y+124+i*85;box(x+24,yy,w-48,68,12,light?'#e7edf7':'#303d55');
        box(x+38,yy+12,44,44,11,['#719ee4','#8d91cf','#76bbab'][i]);
        box(x+96,yy+17,(w-125)*.68,10,5,muted);
        box(x+96,yy+39,(w-125)*.42,8,4,hair);
      }
    }
  }
  const kinds=['notes','files','browser','settings'];
  if(mode==='desktop'){
    for(let i=0;i<4;i++){box(32,94+i*119,69,69,17,accents[i]); text(names[i],32,184+i*119,15,ink); hit(24,84+i*119,100,105,'app',i);}
    box(136,94,296,161,20,light?'#ffffffa8':'#1a2846ad',hair);
    text('09:41',164,176,64,ink,650);text(en?'Today':'今日',168,219,22,muted);
    windowCard(466,114,875,628,names[active],kinds[active]);
    windowCard(126,305,465,420,names[(active+1)%4],kinds[(active+1)%4]);
    hit(466,114,875,46,'layout','split');
    hit(126,305,465,46,'app',(active+1)%4);
  }else{
    for(let i=0;i<4;i++){
      if(i===active) continue;
      const row=i<active?i:i-1;
      windowCard(32,107+row*172,172,119,'','notes',true);
      box(168,190+row*172,42,42,10,accents[i]);
      text(names[i],32,253+row*172,17,ink,600);
      hit(22,96+row*172,196,164,'app',i);
    }
    box(83,641,65,52,14,light?'#ffffff80':'#ffffff20',hair);text('+',103,678,36,ink,400);
    hit(67,630,96,80,'picker',true);
    if(mode==='split'){
      const div=Math.round(244+1164*(options.ratio||.5));
      windowCard(244,80,div-254,721,names[active],kinds[active]);
      windowCard(div+10,80,1398-div,721,names[(active+1)%4],kinds[(active+1)%4]);
      box(div-5,393,10,92,5,light?'#6883a5':'#a3bde5');
      hit(div-20,80,40,721,'divider',true);
      hit(244,80,div-254,46,'layout','stage');
    }else {
      windowCard(244,80,1164,721,names[active],kinds[active]);
      hit(244,80,1164,46,'layout','split');
    }
  }
  // Real Dock affordance, not a separate floating shortcut strip.
  box(466,830,508,54,19,light?'#ffffffa8':'#172238c0',hair);
  for(let i=0;i<8;i++){
    box(482+i*61,840,34,34,9,['#739de5','#a193cf','#75b6ad','#d8b174','#8393bd','#72aace','#be91b9','#6e91d4'][i]);
    text(['N','P','B','S','+','◫','◧','⌂'][i],489+i*61,864,22,'#fff',650);
    if(i<4) hit(474+i*61,830,54,54,'app',i);
    else if(i===4) hit(474+i*61,830,54,54,'picker',true);
    else hit(474+i*61,830,54,54,'layout',['split','stage','desktop'][i-5]);
  }
  if(options.picker){
    g.fillStyle='#0c152b75';g.fillRect(0,48,1440,782);
    box(400,234,640,400,28,paper,hair);
    text(en?'Add and open an app':'添加并打开应用',440,294,30,ink,700);
    box(960,252,48,48,14,hair);text('×',973,285,30,ink);
    hits.length=0;hit(950,245,65,65,'picker',false);
    for(let i=0;i<4;i++){
      const x=445+i*145;box(x,350,118,153,18,light?'#e7edf7':'#303d55');
      box(x+27,373,64,64,16,accents[i]);text(names[i],x+13,475,20,ink,600);
      hit(x,350,118,153,'app',i);
    }
  }
  return c;
}

// The hit coordinates use the same normalized UV space as the rendered canvas.
export function workspaceHit(canvas, u, v) {
  if (!canvas || !Number.isFinite(u) || !Number.isFinite(v)) return null;
  const x=u*canvas.width, y=(1-v)*canvas.height;
  return [...(canvas.opalHits||[])].reverse().find(h=>x>=h.x&&x<=h.x+h.w&&y>=h.y&&y<=h.y+h.h)||null;
}

export function makePhoneCanvas(mode, light, lang) {
  const c=document.createElement('canvas');c.width=540;c.height=1200;
  const g=c.getContext('2d'), en=lang==='en';
  const bg=g.createLinearGradient(0,0,540,1200);bg.addColorStop(0,light?'#e9eefb':'#141c31');bg.addColorStop(1,light?'#cddfe6':'#293b53');
  g.fillStyle=bg;g.fillRect(0,0,540,1200);
  const ink=light?'#26344c':'#edf3ff';
  const label=(s,x,y,n=25)=>{g.fillStyle=ink;g.font=`600 ${n}px system-ui,sans-serif`;g.fillText(s,x,y)};
  const panel=(x,y,w,h,r,fill)=>{g.beginPath();g.roundRect(x,y,w,h,r);g.fillStyle=fill;g.fill()};
  label('09:41',38,62,27);label('OpalDesk',38,145,45);
  label(mode==='cast'?(en?'Cast session':'投屏会话'):(en?'Precision trackpad':'精密触控板'),38,205,28);
  panel(34,255,472,675,38,light?'#ffffffb8':'#35445dcc');
  if(mode==='cast'){
    label(en?'Connected devices':'已连接设备',67,326,26);
    ['Android tablet','macOS / Windows','Web'].forEach((s,i)=>{panel(64,365+i*152,410,117,20,light?'#e0e9f8':'#465b76');label(s,85,431+i*152,25)});
  }else{
    for(let i=0;i<7;i++)for(let j=0;j<9;j++){g.beginPath();g.arc(86+i*61,315+j*64,2.5,0,Math.PI*2);g.fillStyle=light?'#8ca2ba':'#7185a4';g.fill()}
    label(en?'Touch to move':'触控移动',156,866,22);
  }
  panel(34,960,226,110,25,'#789ce0');panel(280,960,226,110,25,'#8fb8c4');
  label(en?'Left':'左键',97,1028,30);label(en?'Right':'右键',343,1028,30);
  panel(192,1157,156,8,4,ink);
  return c;
}

export function makeWorkspaceTexture(THREE, mode, light, lang, options) {
  const tex=new THREE.CanvasTexture(makeWorkspaceCanvas(mode, light, lang, options));
  if('colorSpace' in tex && THREE.SRGBColorSpace) tex.colorSpace=THREE.SRGBColorSpace;
  return tex;
}
