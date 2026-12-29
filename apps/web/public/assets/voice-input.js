// Analyze 20 ms frames at 16 kHz. Silence and pre-roll stay in the browser.
class VoiceInput extends AudioWorkletProcessor {
 constructor(){
  super()
  this.paused=false
  this.ratePhase=0
  this.rateSum=0
  this.rateCount=0
  this.meterFrames=0
  this.meterPeak=0
  this.port.onmessage=({data})=>{
   this.paused=data==="pause"
   this.reset()
  }
  this.reset()
 }
 reset(){
  this.samples=new Int16Array(320)
  this.position=0
  this.frames=[]
  this.loud=0
  this.quiet=0
  this.speech=false
  this.level=0
  this.noisePower=0.000001
 }
 process(inputs){
  const input=inputs[0]?.[0]
  if(!input||this.paused)return true
  for(const rawSample of input){
   this.ratePhase+=16000
   this.rateSum+=rawSample
   this.rateCount++
   if(this.ratePhase<sampleRate)continue
   this.ratePhase-=sampleRate
   const sample=this.rateSum/this.rateCount
   this.rateSum=this.rateCount=0
   this.samples[this.position++]=Math.max(-32768,Math.min(32767,sample*32767))
   this.level+=sample*sample
   if(this.position===320){
    const power=this.level/320
    this.meterPeak=Math.max(this.meterPeak,power)
    if(++this.meterFrames===25){
     this.port.postMessage({power:this.meterPeak})
     this.meterFrames=this.meterPeak=0
    }
    const threshold=Math.max(0.000003, Math.min(0.00012, this.noisePower*5))
    const loud=power>threshold
    if(!this.speech&&!loud) this.noisePower=.96*this.noisePower+.04*power
    this.frames.push(this.samples)
    this.samples=new Int16Array(320)
    this.position=this.level=0
    this.loud=loud?this.loud+1:Math.max(0,this.loud-1)
    this.quiet=loud?0:this.quiet+1
    if(!this.speech&&this.loud>=4){
     this.speech=true
     this.port.postMessage("start")
    }
    if(!this.speech&&this.frames.length>16)this.frames.shift()
    if(this.speech&&(this.quiet>=20||this.frames.length>=500)){
     const samples=new Int16Array(this.frames.length*320)
     this.frames.forEach((frame,i)=>samples.set(frame,i*320))
     this.port.postMessage(samples.buffer,[samples.buffer])
     this.frames=[]
     this.speech=false
     this.loud=this.quiet=0
    }
   }
  }
  return true
 }
}
registerProcessor("voice-input",VoiceInput)
