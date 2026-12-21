"use strict";
const $=id=>document.getElementById(id);
const NS="http://www.w3.org/2000/svg";
const el=(tag,attrs={},parent)=>{const n=document.createElementNS(NS,tag);for(const [k,v] of Object.entries(attrs))n.setAttribute(k,v);parent?.append(n);return n};
const initialLayers=()=>[{id:"cut",name:"Cut",color:"#dc684b",visible:true,locked:false},{id:"stitch",name:"Stitch",color:"#338e88",visible:true,locked:false},{id:"fold",name:"Fold",color:"#985ab9",visible:true,locked:false},{id:"guides",name:"Guides",color:"#507bca",visible:true,locked:false},{id:"notes",name:"Notes",color:"#555555",visible:true,locked:false}];
const fresh=()=>({name:"My curtain pattern",objects:[],layers:initialLayers(),active:"cut",grid:1,showGrid:true,snapGrid:true,snapEnd:true,showMeasures:true});
let project=fresh();
try{const saved=JSON.parse(localStorage.getItem("lyd-designer-v1")||"null");if(saved&&Array.isArray(saved.objects)&&Array.isArray(saved.layers))project={...fresh(),...saved}}catch{}
let tool="select",selected=null,gesture=null,preview=null,polyPoints=[],history=[],future=[],pointers=new Map(),view={x:0,y:0,scale:5},renderFrame=0;
const rid=()=>Math.random().toString(36).slice(2,10);
const round=n=>Math.round(n*1000)/1000,fmt=n=>String(Math.round(n*100)/100);
const activeLayer=()=>project.layers.find(x=>x.id===project.active);
const layerFor=o=>project.layers.find(x=>x.id===o.layer);
const editable=o=>{const l=layerFor(o);return !!l&&l.visible&&!l.locked};
const save=()=>{try{localStorage.setItem("lyd-designer-v1",JSON.stringify(project))}catch(e){status("Local save unavailable. Download JSON to preserve your work.")}};
const snapshot=()=>JSON.stringify(project);
function checkpoint(){history.push(snapshot());if(history.length>80)history.shift();future=[]}
function changed(){save();render();updateInspector()}
function undo(){if(!history.length)return;future.push(snapshot());project=JSON.parse(history.pop());selected=null;changed();syncUI()}
function redo(){if(!future.length)return;history.push(snapshot());project=JSON.parse(future.pop());selected=null;changed();syncUI()}
const status=message=>$("status").textContent=message;
const bounds=()=>{const r=$("drawing").getBoundingClientRect();return{width:r.width,height:r.height}};
function initializeView(){const b=bounds();view.x=b.width/2-55*view.scale;view.y=b.height/2-40*view.scale}
const screen=p=>({x:p.x*view.scale+view.x,y:p.y*view.scale+view.y});
const world=p=>({x:(p.x-view.x)/view.scale,y:(p.y-view.y)/view.scale});
const coords=e=>{const r=$("drawing").getBoundingClientRect();return{x:e.clientX-r.left,y:e.clientY-r.top}};
const dist=(a,b)=>Math.hypot(a.x-b.x,a.y-b.y);
const near=(a,b,eps)=>dist(a,b)<=eps;
function pointsOf(o){if(o.type==="line"||o.type==="measure")return[o.a,o.b];if(o.type==="rect"){const a=o.a,b=o.b;return[a,b,{x:a.x,y:b.y},{x:b.x,y:a.y}]}return o.points||[]}
function snap(p){let best=null,d=12/view.scale;if(project.snapEnd)for(const o of project.objects){if(!layerFor(o)?.visible)continue;for(const q of pointsOf(o)){const t=dist(p,q);if(t<d){d=t;best=q}}}if(best)return{x:best.x,y:best.y};if(project.snapGrid){const g=Math.max(.1,Number(project.grid)||1);return{x:round(Math.round(p.x/g)*g),y:round(Math.round(p.y/g)*g)}}return{x:round(p.x),y:round(p.y)}}
function hitTest(p){let best=null,threshold=12/view.scale;for(const o of [...project.objects].reverse()){if(!editable(o))continue;const t=hitDistance(o,p);if(t<threshold){threshold=t;best=o}}return best}
function pointSegmentDistance(p,a,b){const dx=b.x-a.x,dy=b.y-a.y,t=Math.max(0,Math.min(1,((p.x-a.x)*dx+(p.y-a.y)*dy)/(dx*dx+dy*dy||1)));return dist(p,{x:a.x+t*dx,y:a.y+t*dy})}
function hitDistance(o,p){if(o.type==="line"||o.type==="measure")return pointSegmentDistance(p,o.a,o.b);if(o.type==="rect"){const a=o.a,b=o.b,pts=[a,{x:b.x,y:a.y},b,{x:a.x,y:b.y}];return Math.min(...pts.map((v,i)=>pointSegmentDistance(p,v,pts[(i+1)%4])))}const pts=o.points||[];return pts.length<2?Infinity:Math.min(...pts.slice(1).map((v,i)=>pointSegmentDistance(p,pts[i],v)))}
function add(o){checkpoint();project.objects.push({...o,id:rid(),layer:project.active});selected=project.objects.at(-1)?.id;changed()}
function svgShape(o,parent,isPreview=false){const layer=layerFor(o)||activeLayer(),color=layer?.color||"#555",chosen=!isPreview&&selected===o.id,attrs={fill:"none",stroke:chosen?"#ef9d21":color,"stroke-width":chosen?2.8:1.8,"vector-effect":"non-scaling-stroke","stroke-linecap":"round","stroke-linejoin":"round",opacity:isPreview?.56:1};
if(o.type==="line"||o.type==="measure"){el("line",{...attrs,x1:o.a.x,y1:o.a.y,x2:o.b.x,y2:o.b.y,"stroke-dasharray":o.type==="measure"?"6 3":"none"},parent)}
else if(o.type==="rect"){el("rect",{...attrs,x:Math.min(o.a.x,o.b.x),y:Math.min(o.a.y,o.b.y),width:Math.abs(o.b.x-o.a.x),height:Math.abs(o.b.y-o.a.y)},parent)}
else {const d=(o.points||[]).map((p,i)=>(i?"L":"M")+p.x+","+p.y).join(" ");el("path",{...attrs,d},parent)}
if(project.showMeasures&&!isPreview)dimension(o,parent);
if(chosen){for(const p of pointsOf(o))el("circle",{cx:p.x,cy:p.y,r:5/view.scale,fill:"#ffc66b",stroke:"#fff","stroke-width":1/view.scale},parent)}
}
function dimension(o,parent){const labels=[];
if(o.type==="line"||o.type==="measure"){const len=dist(o.a,o.b);if(len>.03)labels.push({p:{x:(o.a.x+o.b.x)/2,y:(o.a.y+o.b.y)/2},text:fmt(len)+" cm"})}
if(o.type==="rect"){const x=Math.min(o.a.x,o.b.x),y=Math.min(o.a.y,o.b.y),w=Math.abs(o.a.x-o.b.x),h=Math.abs(o.a.y-o.b.y);labels.push({p:{x:x+w/2,y:y},text:fmt(w)+" cm"},{p:{x:x+w,y:y+h/2},text:fmt(h)+" cm"})}
for(const {p,text} of labels){const t=el("text",{x:p.x,y:p.y-6/view.scale,"font-size":12/view.scale,"text-anchor":"middle","font-weight":"600",fill:"#252b35",stroke:"#fff","stroke-width":3/view.scale,"paint-order":"stroke"},parent);t.textContent=text}
}
function render(){cancelAnimationFrame(renderFrame);renderFrame=requestAnimationFrame(draw)}
function draw(){const svg=$("canvas"),b=bounds();svg.replaceChildren();svg.setAttribute("viewBox","0 0 "+b.width+" "+b.height);const group=el("g",{transform:"translate("+view.x+" "+view.y+") scale("+view.scale+")"},svg);const min=world({x:0,y:0}),max=world(b);
el("rect",{x:min.x-100,y:min.y-100,width:max.x-min.x+200,height:max.y-min.y+200,fill:"#f8f9fa"},group);
if(project.showGrid){const g=Math.max(.1,Number(project.grid)||1),nx=Math.ceil((max.x-min.x)/g),ny=Math.ceil((max.y-min.y)/g);if(nx*ny<50000&&g*view.scale>=5){const x0=Math.floor(min.x/g)*g,y0=Math.floor(min.y/g)*g;let d="";for(let x=x0;x<max.x;x+=g)d+="M"+x+" "+min.y+"V"+max.y;for(let y=y0;y<max.y;y+=g)d+="M"+min.x+" "+y+"H"+max.x;el("path",{d,stroke:"#dce3ea","stroke-width":.8,"vector-effect":"non-scaling-stroke",fill:"none"},group)}}
el("line",{x1:0,y1:min.y,x2:0,y2:max.y,stroke:"#b4c0ce","stroke-width":1,"vector-effect":"non-scaling-stroke"},group);el("line",{x1:min.x,y1:0,x2:max.x,y2:0,stroke:"#b4c0ce","stroke-width":1,"vector-effect":"non-scaling-stroke"},group);
for(const l of project.layers){if(!l.visible)continue;for(const o of project.objects.filter(o=>o.layer===l.id))svgShape(o,group)}
if(preview)svgShape(preview,group,true);
if(polyPoints.length){const pts=preview?.points||polyPoints;el("polyline",{points:pts.map(p=>p.x+","+p.y).join(" "),fill:"none",stroke:"#dc684b","stroke-dasharray":"4 4","stroke-width":1.6,"vector-effect":"non-scaling-stroke"},group)}
$("zoomLabel").textContent=Math.round(view.scale/5*100)+"% · cm";$("undo").disabled=!history.length;$("redo").disabled=!future.length}
function syncUI(){$("projectName").value=project.name;for(const id of ["showGrid","snapGrid","snapEnd","showMeasures"])$(id).checked=!!project[id];$("gridSize").value=project.grid;renderLayers();updateInspector();render()}
function renderLayers(){const out=$("layers");out.replaceChildren();for(const l of project.layers){const row=document.createElement("div");row.className="layer"+(project.active===l.id?" active":"");const color=document.createElement("span");color.textContent="●";color.style.color=l.color;const name=document.createElement("span");name.className="name";name.textContent=l.name;name.onclick=()=>{project.active=l.id;save();renderLayers()};const eye=document.createElement("button");eye.textContent=l.visible?"◉":"○";eye.title="Toggle visibility";eye.onclick=()=>{l.visible=!l.visible;changed();renderLayers()};const lock=document.createElement("button");lock.textContent=l.locked?"🔒":"♢";lock.title="Toggle layer lock";lock.onclick=()=>{l.locked=!l.locked;changed();renderLayers()};row.append(color,name,eye,lock);out.append(row)}}
function numField(parent,label,value,change){const row=document.createElement("div");row.className="formrow";const lab=document.createElement("label");lab.textContent=label;const input=document.createElement("input");input.type="number";input.step=".1";input.value=fmt(value);input.addEventListener("change",()=>{const v=Number(input.value);if(Number.isFinite(v)){checkpoint();change(v);changed()}});row.append(lab,input);parent.append(row)}
function updateInspector(){const panel=$("inspector");panel.replaceChildren();const o=project.objects.find(x=>x.id===selected);if(!o){panel.textContent="Select a line or shape to edit exact measurements.";return}const head=document.createElement("div");head.textContent=o.type.toUpperCase()+" · "+(layerFor(o)?.name||"");head.className="badge";panel.append(head);
if(o.type==="rect"){numField(panel,"X (cm)",Math.min(o.a.x,o.b.x),v=>{const w=Math.abs(o.b.x-o.a.x);o.a.x=v;o.b.x=v+w});numField(panel,"Y (cm)",Math.min(o.a.y,o.b.y),v=>{const h=Math.abs(o.b.y-o.a.y);o.a.y=v;o.b.y=v+h});numField(panel,"Width (cm)",Math.abs(o.a.x-o.b.x),v=>{o.b.x=o.a.x+Math.max(0,v)});numField(panel,"Height (cm)",Math.abs(o.a.y-o.b.y),v=>{o.b.y=o.a.y+Math.max(0,v)})}
if(o.type==="line"||o.type==="measure"){for(const [label,p,key] of [["Start X",o.a,"x"],["Start Y",o.a,"y"],["End X",o.b,"x"],["End Y",o.b,"y"]])numField(panel,label+" (cm)",p[key],v=>{p[key]=v});numField(panel,"Length (cm)",dist(o.a,o.b),v=>{const dx=o.b.x-o.a.x,dy=o.b.y-o.a.y,ang=Math.atan2(dy,dx);o.b.x=round(o.a.x+v*Math.cos(ang));o.b.y=round(o.a.y+v*Math.sin(ang))})}
if(o.points){const info=document.createElement("p");info.textContent=o.points.length+" editable vector points (move with Select).";panel.append(info)}
}
function selectTool(value){tool=value;preview=null;gesture=null;polyPoints=[];document.querySelectorAll(".tool").forEach(b=>b.classList.toggle("active",b.dataset.tool===value));status(value==="poly"?"Tap points. Double-tap or Enter to finish.":value==="pan"?"Drag to pan, pinch to zoom.":"Tool: "+value);render()}
$("tools").onclick=e=>{const b=e.target.closest("[data-tool]");if(b)selectTool(b.dataset.tool)};
function clone(o){return structuredClone(o)}
function translate(o,dx,dy){if(o.a){o.a.x+=dx;o.a.y+=dy;o.b.x+=dx;o.b.y+=dy}if(o.points)for(const p of o.points){p.x+=dx;p.y+=dy}}
function applyMove(base,dx,dy){const original=project.objects.find(x=>x.id===base.id);if(!original)return;const copy=clone(base);translate(copy,dx,dy);Object.assign(original,copy)}
function pointerDown(e){e.preventDefault();$("drawing").setPointerCapture(e.pointerId);const s=coords(e);pointers.set(e.pointerId,{...s,type:e.pointerType});
if(pointers.size===2){gesture=null;preview=null;const a=[...pointers.values()];const mid={x:(a[0].x+a[1].x)/2,y:(a[0].y+a[1].y)/2};gesture={kind:"pinch",distance:dist(a[0],a[1]),scale:view.scale,anchor:world(mid),origin:{...view}};return}
if(pointers.size>2)return;
const p=world(s),pt=snap(p);
if(tool==="pan"||e.button===1||(e.pointerType==="touch"&&e.isPrimary===false)){gesture={kind:"pan",start:s,origin:{...view}};return}
if(tool==="select"){const hit=hitTest(p);selected=hit?.id||null;gesture=hit?{kind:"move",start:p,base:clone(hit),moved:false}:{kind:"idle"};updateInspector();render();return}
if(tool==="poly"){if(e.detail>=2&&polyPoints.length>=2){finalizePoly();return}if(activeLayer()?.locked){status("Unlock the active layer first");return}polyPoints.push(pt);preview={type:"poly",points:[...polyPoints,pt],layer:project.active};render();return}
if(activeLayer()?.locked){status("Unlock the active layer first");return}
gesture={kind:"draw",start:pt,last:pt,points:[pt],pointer:e.pointerId};
preview=tool==="rect"?{type:"rect",a:pt,b:pt,layer:project.active}:tool==="pen"?{type:"pen",points:[pt],layer:project.active}:{type:tool,a:pt,b:pt,layer:project.active};render()}
function pointerMove(e){const s=coords(e);if(pointers.has(e.pointerId))pointers.set(e.pointerId,{...s,type:e.pointerType});const pt=snap(world(s));$("cursorLabel").textContent=fmt(pt.x)+", "+fmt(pt.y)+" cm";
if(pointers.size===2&&gesture?.kind==="pinch"){const a=[...pointers.values()],mid={x:(a[0].x+a[1].x)/2,y:(a[0].y+a[1].y)/2};view.scale=Math.max(.35,Math.min(50,gesture.scale*dist(a[0],a[1])/Math.max(1,gesture.distance)));view.x=mid.x-gesture.anchor.x*view.scale;view.y=mid.y-gesture.anchor.y*view.scale;render();return}
if(!gesture){if(tool==="poly"&&polyPoints.length){preview={type:"poly",points:[...polyPoints,pt],layer:project.active};render()}return}
if(gesture.kind==="pan"){view.x=gesture.origin.x+s.x-gesture.start.x;view.y=gesture.origin.y+s.y-gesture.start.y;render()}
else if(gesture.kind==="move"){if(dist(gesture.start,world(s))>2/view.scale){if(!gesture.moved){checkpoint();gesture.moved=true}const q=snap(world(s));applyMove(gesture.base,q.x-gesture.start.x,q.y-gesture.start.y);render()}}
else if(gesture.kind==="draw"){gesture.last=pt;if(tool==="pen"){const raw=world(s);if(dist(raw,gesture.points.at(-1))>=.14){gesture.points.push(raw);preview.points=[...gesture.points]}}else if(preview)preview.b=pt;render()}}
function pointerUp(e){if(!pointers.has(e.pointerId))return;pointers.delete(e.pointerId);if(gesture?.kind==="pinch"){if(pointers.size<2)gesture=null;return}if(!gesture)return;
if(gesture.kind==="draw"&&preview){const o=clone(preview),valid=o.points?o.points.length>1&&dist(o.points[0],o.points.at(-1))>.1:dist(o.a,o.b)>.1;preview=null;if(valid)add(o)}
if(gesture.kind==="move"&&gesture.moved){changed()}gesture=null;render()}
function pointerCancel(e){pointers.delete(e.pointerId);if(!pointers.size){gesture=null;preview=null;render()}}
const canvas=$("drawing");canvas.addEventListener("pointerdown",pointerDown);canvas.addEventListener("pointermove",pointerMove);canvas.addEventListener("pointerup",pointerUp);canvas.addEventListener("pointercancel",pointerCancel);canvas.addEventListener("contextmenu",e=>e.preventDefault());
canvas.addEventListener("wheel",e=>{e.preventDefault();const p=coords(e),anchor=world(p),factor=e.deltaY<0?1.12:1/1.12;view.scale=Math.max(.35,Math.min(50,view.scale*factor));view.x=p.x-anchor.x*view.scale;view.y=p.y-anchor.y*view.scale;render()},{passive:false});
function finalizePoly(){if(polyPoints.length>1)add({type:"poly",points:polyPoints.map(p=>({...p}))});polyPoints=[];preview=null;render()}
document.addEventListener("keydown",e=>{const typing=["INPUT","TEXTAREA","SELECT"].includes(document.activeElement?.tagName);if(typing)return;if((e.ctrlKey||e.metaKey)&&e.key.toLowerCase()==="z"){e.preventDefault();e.shiftKey?redo():undo()}else if((e.ctrlKey||e.metaKey)&&e.key.toLowerCase()==="y"){e.preventDefault();redo()}else if(e.key==="Escape"){polyPoints=[];gesture=null;preview=null;selected=null;render();updateInspector()}else if(e.key==="Enter"&&tool==="poly")finalizePoly();else if(e.key==="Delete"||e.key==="Backspace")removeSelected()});
function removeSelected(){if(!selected)return;const o=project.objects.find(x=>x.id===selected);if(!o||!editable(o))return;checkpoint();project.objects=project.objects.filter(x=>x.id!==selected);selected=null;changed()}
$("delete").onclick=removeSelected;
$("duplicate").onclick=()=>{const o=project.objects.find(x=>x.id===selected);if(!o||!editable(o))return;const copy=clone(o);copy.id=rid();translate(copy,2,2);checkpoint();project.objects.push(copy);selected=copy.id;changed()};
$("undo").onclick=undo;$("redo").onclick=redo;
$("projectName").onchange=e=>{project.name=e.target.value;save()};
for(const id of ["showGrid","snapGrid","snapEnd","showMeasures"])$(id).onchange=e=>{project[id]=e.target.checked;changed()};
$("gridSize").onchange=e=>{project.grid=Math.max(.1,Number(e.target.value)||1);changed()};
$("addSeam").onclick=()=>{const o=project.objects.find(x=>x.id===selected),n=Number($("allowance").value);if(!o||o.type!=="rect"||!editable(o)){status("Select an unlocked rectangle for seam allowance");return}if(!(n>0)){status("Enter a seam allowance greater than 0");return}const x0=Math.min(o.a.x,o.b.x)-n,x1=Math.max(o.a.x,o.b.x)+n,y0=Math.min(o.a.y,o.b.y)-n,y1=Math.max(o.a.y,o.b.y)+n;const item={type:"rect",a:{x:x0,y:y0},b:{x:x1,y:y1},layer:"cut",id:rid()};checkpoint();project.objects.push(item);selected=item.id;changed();status("Added "+n+" cm outward seam allowance")};
$("curtainTemplate").onclick=()=>{checkpoint();const x=10,y=10,w=140,h=220;const objects=[{type:"rect",a:{x,y},b:{x:x+w,y:y+h},layer:"cut"},{type:"line",a:{x,y:y+12},b:{x:x+w,y:y+12},layer:"fold"},{type:"line",a:{x,y:y+h-10},b:{x:x+w,y:y+h-10},layer:"fold"},{type:"line",a:{x:x+3,y},b:{x:x+3,y:y+h},layer:"stitch"},{type:"line",a:{x:x+w-3,y},b:{x:x+w-3,y:y+h},layer:"stitch"}];project.objects.push(...objects.map(o=>({...o,id:rid()})));selected=project.objects.at(-1).id;changed();fitDrawing();status("Example 140 × 220 cm curtain panel; adjust dimensions to your measurements.")};
function fitDrawing(){if(!project.objects.length){initializeView();render();return}const pts=project.objects.flatMap(pointsOf);if(!pts.length)return;const xs=pts.map(p=>p.x),ys=pts.map(p=>p.y),minx=Math.min(...xs),maxx=Math.max(...xs),miny=Math.min(...ys),maxy=Math.max(...ys),b=bounds();view.scale=Math.min(30,Math.max(.35,Math.min((b.width-75)/Math.max(15,maxx-minx),(b.height-75)/Math.max(15,maxy-miny))));view.x=b.width/2-(minx+maxx)/2*view.scale;view.y=b.height/2-(miny+maxy)/2*view.scale;render()}
$("center").onclick=fitDrawing;
$("clear").onclick=()=>{if(!confirm("Delete all shapes in this drawing?"))return;checkpoint();project.objects=[];selected=null;changed()};
function download(name,data,mime){const url=URL.createObjectURL(new Blob([data],{type:mime}));const a=document.createElement("a");a.href=url;a.download=name;a.click();setTimeout(()=>URL.revokeObjectURL(url),1200)}
const safeName=()=>project.name.replace(/[^a-z0-9 _-]/gi,"").trim().replace(/\s+/g,"-")||"sewing-pattern";
$("save").onclick=()=>download(safeName()+".json",JSON.stringify(project,null,2),"application/json");
$("open").onclick=()=>$("fileInput").click();
$("fileInput").onchange=async e=>{const file=e.target.files?.[0];if(!file)return;try{const imported=JSON.parse(await file.text());if(!Array.isArray(imported.objects)||!Array.isArray(imported.layers)||imported.objects.length>20000)throw Error("Invalid project");checkpoint();project={...fresh(),...imported};selected=null;syncUI();save();fitDrawing();status("Project opened")}catch(err){alert("Could not open project: "+err.message)}e.target.value=""};
function exportSVG(){const objs=project.objects.filter(o=>layerFor(o)?.visible),pts=objs.flatMap(pointsOf);if(!pts.length){status("Draw something before exporting");return}
const xs=pts.map(p=>p.x),ys=pts.map(p=>p.y),margin=2,minx=Math.min(...xs)-margin,miny=Math.min(...ys)-margin,maxx=Math.max(...xs)+margin,maxy=Math.max(...ys)+margin,w=Math.max(1,maxx-minx),h=Math.max(1,maxy-miny);
const esc=s=>String(s).replace(/[&"<>'\u0000-\u001f]/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&apos;"}[c]||""));
const shapes=objs.map(o=>{const col=layerFor(o)?.color||"#222",common=' fill="none" stroke="'+col+'" stroke-width="0.04" stroke-linecap="round" stroke-linejoin="round"';if(o.type==="rect")return'<rect x="'+Math.min(o.a.x,o.b.x)+'" y="'+Math.min(o.a.y,o.b.y)+'" width="'+Math.abs(o.b.x-o.a.x)+'" height="'+Math.abs(o.b.y-o.a.y)+'"'+common+'/>';if(o.a)return'<line x1="'+o.a.x+'" y1="'+o.a.y+'" x2="'+o.b.x+'" y2="'+o.b.y+'"'+common+'/>';return'<polyline points="'+o.points.map(p=>p.x+','+p.y).join(" ")+'"'+common+'/>'}).join("\n");
const doc='<?xml version="1.0" encoding="UTF-8"?>\n<svg xmlns="http://www.w3.org/2000/svg" width="'+(w*10)+'mm" height="'+(h*10)+'mm" viewBox="'+minx+' '+miny+' '+w+' '+h+'"><title>'+esc(project.name)+'</title>\n'+shapes+'\n</svg>';
download(safeName()+".svg",doc,"image/svg+xml;charset=utf-8");status("SVG exported with 1 unit = 1 cm; print at 100%")}
$("exportSVG").onclick=exportSVG;
$("print").onclick=()=>{status("Export SVG for accurate physical printing; verify with ruler after printing.");alert("For accurate full-size patterns, export SVG and print at 100% using an SVG/PDF layout tool. The browser print preview is not calibrated for large patterns.")};
$("settingsToggle").onclick=()=>$("settings").classList.toggle("open");
window.addEventListener("resize",render);
initializeView();syncUI();status("Ready. Choose Rectangle to make your first curtain panel.");
