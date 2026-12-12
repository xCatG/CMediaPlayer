// Generate the original, silent 4:3 demo and its cover. Node 22 and FFmpeg with libvpx.
import {spawn} from "node:child_process";
import {mkdirSync} from "node:fs";
import {once} from "node:events";
const w=480,h=360,fps=24,duration=12;
const root="app/src/main/res";
for(const dir of ["raw","drawable-nodpi"])mkdirSync(root+"/"+dir,{recursive:true});
const target=root+"/raw/night_train.webm";
const cover=root+"/drawable-nodpi/night_train.webp";
const encoder=spawn("ffmpeg",["-loglevel","error","-n","-f","rawvideo","-pix_fmt","rgb24","-s",w+"x"+h,"-r",String(fps),"-i","-",
  "-c:v","libvpx-vp9","-pix_fmt","yuv420p","-b:v","0","-crf","16","-speed","3","-row-mt","1","-g","24",target,
  "-vf","select=eq(n\\,144)","-frames:v","1","-c:v","libwebp","-quality","96",cover],{stdio:["pipe","inherit","inherit"]});
const done=once(encoder,"exit");
const image=Buffer.alloc(w*h*3);
const mix=(a,b,t)=>[16,8,0].reduce((c,s)=>c|(Math.round(((a>>s)&255)*(1-t)+((b>>s)&255)*t)<<s),0);
function rect(x,y,width,height,color){
  x=Math.floor(x);y=Math.floor(y);
  const end=Math.min(w,x+width);
  for(let j=Math.max(0,y);j<Math.min(h,y+height);j++){
    for(let i=Math.max(0,x),b=(j*w+i)*3;i<end;i++,b+=3){
      image[b]=color>>16;image[b+1]=color>>8;image[b+2]=color;
    }
  }
}
let seed=1093;
const rand=()=>((seed=Math.imul(1664525,seed)+1013904223>>>0)/4294967296);
const sin=Math.sin, tau=Math.PI*2;
const sky=[0x0b1039,0x302269,0x883884,0xec627a,0xffbd73];
for(let y=0;y<224;y++){
  const t=y/56, i=Math.floor(t);
  rect(0,y,w,1,mix(sky[i],sky[i+1],t-i));
}
for(let y=-54;y<55;y++){
  const b=Math.round(Math.sqrt(54*54-y*y));
  if(y<15||y%7>1)rect(320-b,134+y,b*2+1,1,mix(0xfff9ba,0xff9352,(y+54)/109));
}
for(let i=0;i<90;i++)rect(rand()*w,105+rand()*89,rand()*78,rand()*2,rand()>.5?0xfa8b89:0xca5378);
for(let i=0;i<4;i++){
  for(let x=0;x<w;x++){
    const y=148+i*19+sin(x*.044+i*3)*10+sin(x*.015+i*4)*22+sin(x*.097)*2+rand()*3;
    rect(x,y,1,235-y+1,[0x974278,0x663570,0x3f2a62,0x25204c][i]);
  }
}
for(let i=0;i<87;i++){
  const x=rand()*w,y=193+rand()*38;
  rect(x,y,6+rand()*18,236-y,0x191a3e);
  if(i%6===0)rect(x+2,y-10,1,10,0x191a3e);
  for(let j=0;j<18;j++)rect(x+rand()*7,y+rand()*25,2,1,[0xffac70,0xfc8e94,0x9089c5,0x181938][j%4]);
}
for(let y=235;y<h;y++)rect(0,y,w,1,mix(0x98477b,0x111632,(y-235)/125));
const stars=Array.from({length:145},()=>[rand()*w,rand()*112,rand()*tau]);
const ripples=Array.from({length:510},()=>[rand()*w,rand()*123+235,rand()*22+2,rand()*tau]);
const base=Buffer.from(image);
for(let f=0;f<duration*fps;f++){
  const t=f/(duration*fps),angle=t*tau;
  base.copy(image);
  for(const [x,y,phase] of stars){
    const bright=sin(phase+angle*3);
    rect(x,y,1,1,mix(0x7358a6,0xffeddc,(bright+1)/2));
    if(bright>.986){rect(x-1,y,3,1,0xffefc8);rect(x,y-2,1,5,0xffefc8)}
  }
  for(const [x,y,s,phase] of ripples){
    const a=sin(angle*2+phase);
    rect(x+a*5,y,s,1,Math.abs(x-313)<22+phase*5?mix(0xb15d79,0xffb675,.5+a*.5):0x402654);
  }
  rect(0,251,w,12,0x121734);rect(0,251,w,2,0x281931);
  for(let x=0;x<w;x+=75){
    rect(x+12,257,14,103,0x0a1029);
    for(let i=0;i<17;i++)rect(x-4+i,262+i,46-2*i,1,0x0a1029);
    rect(x+13,280,2,60,0x3b2751);
  }
  for(let n=0;n<5;n++){
    const x=Math.floor(493-t*1050+n*102),y=218;
    rect(x,y+6,101,25,0x161931);rect(x+5,y+1,93,26,0xecd4b2);
    rect(x+12,y-2,18,3,0x3e3751);
    for(let j=0;j<7;j++)rect(x+5-j,y+j,92+j,1,0xffffff-0x262333);
    rect(x+2,y+8,96,12,0x27304c);
    for(let j=0;j<9;j++){
      rect(x+5+j*10,y+9,8,9,0xffc076);
      rect(x+5+j*10,y+9,8,4,0xffedb0);
      if((n*5+j)%3===0)rect(x+8+j*10,y+14,3,4,0x775062);
    }
    rect(x+2,y+21,96,4,0xec5359);rect(x+5,y+27,90,3,0x3d3653);
    if(n===0)rect(x-2,y+21,5,3,0xffffca);
  }
  for(let x=12;x<w;x+=155){
    rect(x,166,4,85,0x110f27);rect(x-9,173,41,3,0x120e27);
    rect(x+11,169,2,4,0x15132f);
    for(let i=0;i<155;i++)rect(x+i,176+5*sin(Math.PI*i/155),1,1,0x211435);
  }
  for(let x=0;x<w;x++){
    const y=326+8*sin(x*.06)+12*sin(x*.035)-Math.pow(Math.abs(x-240)/240,6)*69+rand()*2;
    rect(x,y,1,110,0x070f24);
    if(x%4===0)rect(x,y-5,2,7,0x070f24);
  }
  if(!encoder.stdin.write(image))await once(encoder.stdin,"drain");
}
encoder.stdin.end();
const [code]=await done;
if(code)throw Error("FFmpeg exited with "+code);
