const $ = selector => document.querySelector(selector)
const main = $('main'), dialog = $('dialog')
const tabs = ['Home','Mosam Check','Voice Jar','Settings']
let step = 0, tab = 0, lang = 'te', demo = 0, mic = false, family = '', enabled = true, floating = false
let keyboardDemo = false
let recording = false, assistant = 'Ready to speak', check = '', memories = [], playing, toast, transition, playback
const fields = {name:'',phone:'',message:''}
const esc = value => value.replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('"','&quot;')
const btn = (label, action, css='', extra='') => `<button type="button" class="${css}" data-action="${action}" ${extra}>${label}</button>`
const alt = (label, action) => btn(label,action,'secondary')
const row = content => '<div class="row">'+content+'</div>'
const icon=(name,size=24)=>name?'<svg width="'+size+'" height="'+size+'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="'+(name==='more'?3:1.75)+'" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="'+paths[name]+'"/></svg>':''
const note=t=>'<p>'+t+'</p>'
const title=t=>'<h2>'+t+'</h2>'
const heading=t=>'<h1>'+t+'</h1>'
const copy=t=>'<div class="copy">'+t+'</div>'
const group=t=>'<section>'+t+'</section>'
const stack=t=>'<div class="stack">'+t+'</div>'
const middle=t=>'<div class="middle">'+t+'</div>'
const link=(t,a)=>btn(t,a,'link')
const circle=(name,label,a,css='')=>btn(icon(name,css==='mic'?32:24),a,'round '+css,'aria-label="'+esc(label)+'"')
const space='<div class="space"></div>'
const wave=(css='')=>'<svg class="wave '+css+'" aria-hidden="true" viewBox="0 0 176 48" preserveAspectRatio="none">'+Array.from({length:37},(_,i)=>{
 const h=48*(.045+(1-Math.abs(i-18)/19)*(.22+i*7%13/16)*.4)
 return '<path d="M'+((i+.5)*176/37)+' '+(24-h)+'v'+(h*2)+'"/>'
}).join('')+'</svg>'
function item(glyph,label,action,detail='',mode='',value=false){
 let end=icon('next',20),extra=''
 if(mode==='switch'){end='<i></i>';extra='role="switch" aria-checked="'+value+'"'}
 if(mode==='choice'){end=value?icon('check'):'';extra='aria-pressed="'+value+'"'}
 if(mode==='danger')end=''
 return btn(icon(glyph)+'<span>'+label+(detail?note(detail):'')+'</span>'+end,action,'item '+mode,extra)
}
const languages=()=>group(item('','తెలుగు','te','','choice',lang==='te')+item('','English','en','','choice',lang==='en'))
const contact=()=>stack('<label>Name<input id="name" value="'+esc(fields.name)+'"></label><label>Phone number<input id="phoneNumber" type="tel" value="'+esc(fields.phone)+'"></label>'+
 alt(icon('user',20)+'Choose from contacts','pick')+btn('Save contact','save','',fields.phone.trim()?'':'disabled'))
const sample='[Demo] Amma, I will call tonight.'
const keyboard=()=>item('mic','Floating mic','floating',floating?'On · Above your regular keyboard':'Set up above your keyboard')+note('Demo inserts sample text. Only you can send it.')
function onboarding(){
 const progress='<div class="progress">'+(step?circle('back','Back','back','soft'):'')+title('Close')+space+note((step+1)+' of 2')+'</div>'
 if(keyboardDemo){
   const busy=assistant==='Processing preview'
   const draft=assistant==='Sample text ready'?sample:''
   const panel=recording?controls():busy?loading('Processing sample…')+link('Cancel','cancel'):
      circle('mic','Demo microphone','record')
   return row(title('Floating mic · Simulation')+link('Close','open'))+note('Test message · Nothing will be sent')+space+'<div class="floating">'+panel+'</div>'+
     '<label>Message<input id="draft" value="'+draft+'"></label>'+
     '<div class="keys" aria-hidden="true">Q W E R T Y U I O P<br>A S D F G H J K L<br>Z X C V B N M<br>Space</div>'
 }
 if(step===0){
   const phrase=lang==='te'?'అమ్మా, రాత్రి ఫోన్ చేస్తాను.':'Amma, I’ll call tonight.'
   return progress+heading('Speak a message')+copy('Tap the mic. Speak. Review before sending.')+space+
    note('How it works')+'<div class="example">'+copy(['Message','Speaking…','Processing…',phrase][demo])+
    middle([icon('mic'),wave('live'),loading('Processing…'),icon('check')][demo])+'</div>'+space+
    note('Preferred language')+languages()+btn('Continue','next')
 }
 const busy=assistant==='Processing preview'
 const done=assistant==='Sample text ready'
 const practice=!mic?btn('Allow microphone','permission'):recording?controls():busy?loading('Processing sample…')+link('Cancel','cancel'):
   done?'<label>Practice draft<input id="draft" value="'+sample+'"></label>'+note('Review or edit. Nothing is sent.')+link('Try again','cancel'):btn(icon('mic')+'Tap to speak','record')
 return progress+heading('Try voice typing')+copy('Simulation only. No audio is recorded.')+space+practice+space+
    (recording||busy?'':done?btn('Open Close','open'):link('Set up later','open'))
}
const controls=()=>middle(note('Recording')+'<div class="controls">'+circle('cancel','Cancel recording','cancel','soft')+wave('live')+circle('check','Finish recording','finish')+'</div>')
const loading=t=>'<div class="loading" role="status"><i></i>'+note(t)+'</div>'
const playButton=(m,i,detail=false)=>circle(playing===m?'stop':'play',(playing===m?'Stop ':'Play ')+m.name,'play:'+i,playing===m||detail?'':'soft')
function memory(m,i,more=true){
 return '<div class="memory">'+playButton(m,i)+btn(esc(m.name)+note('0:06 · '+m.date),more?'more:'+i:'tab2','name')+(more?circle('more','Options for '+m.name,'more:'+i,'plain'):'')+'</div>'
}
function home(){
 let content=row(btn(icon('wave',20)+'Speak','record')+alt(icon('listen',20)+'Listen','listen'))
 if(recording)content=controls()+note('Audio is discarded when you finish.')
 else if(assistant==='Processing preview')content=loading('Processing preview…')
 else if(assistant!=='Ready to speak')content=(assistant==='Something went wrong'?'<div class="danger">Recording failed. Try again.</div>':copy(sample))+link('Reset preview','cancel')
 return heading('Close')+stack(item('','Voice assistant','enabled',enabled?'In-app preview':'Off','switch',enabled)+(enabled?content+(assistant==='Ready to speak'?keyboard():''):''))+
 group(item('phone','Call Family','call',esc(savedName)))+
 group('<div class="line">'+title('Recent memories')+link('Voice Jar','tab2')+'</div>'+(memories.slice(0,3).map((m,i)=>memory(m,i,false)).join('')||note('No voice memories yet.')))+item('shield','Mosam Check','tab1')
}
function mosam(){
 const top=heading('Mosam Check')
 if(check==='loading')return top+loading('Preparing a simulated result…')
 if(check)return top+note('Simulated result · '+check.toLowerCase())+'<div class="warning">'+icon('warning',32)+'</div><div class="danger" lang="te">జాగ్రత్త. ఇది మోసం కావచ్చు.</div><div lang="te">ఇది నమూనా విశ్లేషణ మాత్రమే. డబ్బు పంపవద్దు, లింక్ తెరవవద్దు. మీ కుటుంబ సభ్యుడితో నిర్ధారించుకోండి. డబ్బు పోయి ఉంటే 1930కి కాల్ చేయండి.</div>'+note('This sample can’t confirm that a message is safe.')+stack(btn(icon('phone',20)+'Call Family','call')+alt(icon('phone',20)+'Call 1930','1930')+row(link('Listen again','later')+link('Check another','again')))
 return top+note('Demo only. Close can’t verify whether a message is safe.')+(recording?controls()+note('This recording will be discarded.'):
 '<div class="voice">'+middle(circle('mic','Record your concern','record','mic')+copy('Tap to record'))+'</div>'+group('<label>Message<textarea rows="4" id="message">'+esc(fields.message)+'</textarea></label>'+link('Paste message','paste'))+btn('Check message','check','',fields.message.trim()?'':'disabled'))
}
function jar(){
 return heading('Voice Jar')+(recording?controls()+note('Finish to save this recording on your device.'):
 row(btn(icon('mic',20)+'Record','record')+alt(icon('upload',20)+'Import audio','import'))+
 (memories.length?group(memories.map((m,i)=>memory(m,i)).join('')):'<div class="empty">'+middle(wave()+title('No memories yet')+note('Recordings and imports stay on this device.'))+'</div>'))
}
function settings(){
 return heading('Settings')+group(note('Preferences')+item('language','Language','language',lang==='te'?'తెలుగు':'English')+item('wave','Voice assistant','enabled','In-app preview','switch',enabled)+(enabled?keyboard():'')+item('mic','Practice voice typing','practice'))+
 group(note('Family and permissions')+item('user','Trusted contact','contact',esc(savedName||family||'Add a person'))+item('mic','Microphone','permission',mic?'Allowed':'Request access'))+
 group(note('Privacy and data')+item('trash','Delete all voice memories','clear','','danger')+'<div class="privacy">'+note('Recordings stay on this device. Clearing app data or uninstalling Close removes them.')+'</div>')
}
let savedName=''
function sheet(label,body){
 dialog.className='sheet'
 $('form').innerHTML=title(label)+body
 dialog.showModal()
}
function details(m,i){
 sheet(esc(m.name),note('0:06 · '+m.date+' · '+m.time)+'<div class="memory">'+playButton(m,i,true)+wave()+'</div>'+group(item('edit','Rename','rename:'+i)+item('share','Share','share:'+i)+item('trash','Delete','delete:'+i,'','danger')))
}
function render(reset=false){
 const setup=step<6
 main.className=setup?'setup':''
 main.innerHTML=setup?onboarding():[home,mosam,jar,settings][tab]()
 $('nav').innerHTML=setup?'':tabs.map((name,i)=>btn('<i>'+icon(['home','shield','jar','settings'][i])+'</i>'+name,'tab'+i,'',i===tab?'aria-current="page"':'')).join('')
 if(reset){main.scrollTop=0;if(!matchMedia('(prefers-reduced-motion: reduce)').matches)main.animate([{opacity:.3},{opacity:1}],{duration:180})}
}
function notify(text){
 clearTimeout(toast)
 $('output').textContent=text
 toast=setTimeout(()=>$('output').textContent='',2600)
}
function ask(label,body,ok,action){
 $('form').innerHTML=title(label)+body+row(btn('Cancel','dismiss','link')+btn(ok,action,'link'))
 dialog.showModal()
}
function analyse(source){
 recording=false
 main.scrollTop=0
 check='loading'
 setTimeout(()=>{check=source;if(tab===1)render(true)},850)
}
function addMemory(prefix){
 const now=new Date()
 memories.unshift({name:prefix+' '+(memories.length+1),date:now.toLocaleDateString('en-US',{dateStyle:'medium'}),time:now.toLocaleTimeString('en-US',{timeStyle:'short'})})
 notify('Simulated clip · No audio stored')
}
function start(){
 clearTimeout(transition)
 clearTimeout(playback)
 recording=true
 playing=null
 if(tab===0)assistant='Recording'
}
function cancel(){
 clearTimeout(transition)
 recording=false
 assistant='Ready to speak'
}
function navigate(i){
 if(tab!==i && recording)cancel()
 tab=i
 render(true)
}
document.oninput=({target:t})=>{
 if(t.id==='newName'||t.id==='draft')return
 const key=t.id==='phoneNumber'?'phone':t.id
 fields[key]=t.value
 if(key!=='name') $(key==='phone'?'[data-action=save]':'[data-action=check]').disabled=!t.value.trim()
}
$('#restart').onclick=()=>location.reload()
document.onkeydown=e=>{
 if(e.key!=='Escape'||dialog.open)return
 if(recording){cancel();render();return}
 if(keyboardDemo){keyboardDemo=false;cancel();step=6;render(true);return}
 if(step>0&&step<6){cancel();step--;render(true)}
 else if(step===6)navigate(0)
}
document.onclick=e=>{
 const action=e.target.closest('[data-action]')?.dataset.action
 if(!action)return
 const [key,i]=action.split(':'), item=memories[i]
 const inSheet=dialog.open&&dialog.className==='sheet'
 if(dialog.open)dialog.close()
 dialog.className=''
 if(key.startsWith('tab'))return navigate(Number(key.at(-1)))
 switch(key){
 case 'back':cancel();$('output').textContent='';step--;return render(true)
 case 'language':return sheet('Language',note('Menus stay in English for now.')+languages())
 case 'contact':return sheet('Trusted contact',contact())
 case 'more':return details(item,i)
 case 'paste':
   return ask('Simulated clipboard',note('Paste a sample message into the field?'),'Paste','pasted')
 case 'pasted':fields.message='Please send your OTP to claim a prize.';break
 case 'next':$('output').textContent='';step++;return render(true)
 case 'te':case 'en':lang=key;break
 case 'practice':cancel();step=0;tab=0;break
 case 'open':keyboardDemo=false;cancel();step=6;tab=0;break
 case 'pick':return ask('Simulated contact picker',note('Use a fictional family contact in this preview.'),'Anu · 0000000000','picked')
 case 'picked':savedName=fields.name='Anu';family=fields.phone='0000000000';break
 case 'save':family=fields.phone.trim();savedName=fields.name.trim();notify('Trusted contact saved for this preview');break
 case 'call':if(recording)cancel();render();if(!family){notify('Add a trusted family number first.');return navigate(3)}
 case '1930':return ask('Simulated dialer',note(esc(key==='1930'?key:family)+' · No call will be placed.'),'Done','dismiss')
 case 'enabled':enabled=!enabled;cancel();break
 case 'floating':
   return ask('Floating mic · Simulation',note('Android uses Accessibility to place the mic above your keyboard and insert a sample draft. This preview uses no device permissions.'),'Try demo','keyboard')
 case 'keyboard':floating=true;keyboardDemo=true;step=1;tab=0;cancel();break
 case 'permission':case 'record':
   dialog.className=''
   if(mic){if(key==='permission')return notify('Simulated microphone access granted');start();break}
   $('form').innerHTML=title('Allow Close to record audio?')+note('Simulation only. The browser will never access your microphone.')+btn('While using the app','allow:'+key)+alt('Only this time','once:'+key)+alt('Don’t allow','deny:'+key)
   return dialog.showModal()
 case 'once':case 'allow':mic=key==='allow'||i==='permission';if(i==='record')start();else notify('Simulated microphone access granted');break
 case 'deny':notify('Microphone permission is needed to record audio.');break
 case 'cancel':cancel();break
 case 'finish':
   recording=false
   if(tab===2)addMemory('Voice memory')
   if(tab===1)analyse('VOICE RECORDING')
   if(tab===0){assistant='Processing preview';transition=setTimeout(()=>{assistant='Sample text ready';if(tab===0)render()},700)}
   break
 case 'listen':cancel();assistant='Sample text ready';break
 case 'later':return notify('Telugu speech playback is planned for a later phase.')
 case 'check':analyse('PASTED MESSAGE');break
 case 'again':check=fields.message='';return render(true)
 case 'import':return ask('Simulated file picker',note('Family greeting.m4a · Sample audio'),'Import','imported')
 case 'imported':addMemory('Imported memory');break
 case 'play':
   if(recording)return notify('Finish or cancel the recording first.')
   clearTimeout(playback)
   playing=playing===item?null:item
   if(playing){
     notify('Simulated playback · No sound')
     playback=setTimeout(()=>{
       playing=null
       if(step===6&&(tab===0||tab===2))render()
       if(dialog.open&&dialog.querySelector('[data-action="play:'+i+'"]'))details(item,i)
     },6000)
   }
   break
 case 'rename':return ask('Rename memory','<input aria-label="Name" id="newName" value="'+esc(item.name)+'">','Save','renamed:'+i)
 case 'renamed':if(!$('#newName').value.trim())return notify('Enter a name first');item.name=$('#newName').value.trim();break
 case 'share':return ask('Share voice memory',note(esc(item.name)+' · Simulated share sheet. Nothing will be sent.'),'Done','dismiss')
 case 'delete':return ask('Delete memory?',note('This removes the private recording from this device.'),'Delete','remove:'+i)
 case 'remove':if(playing===item)playing=null;memories.splice(Number(i),1);break
 case 'clear':return ask('Delete all voice memories?',note('All private recordings in Voice Jar will be permanently removed.'),'Delete all','cleared')
 case 'cleared':memories=[];playing=null;break
 default:return
 }
 render()
 if(key==='play'&&inSheet)details(item,i)
}
dialog.addEventListener('click',e=>{if(e.target===dialog)dialog.close()})
render()
setInterval(()=>{
 if(step===0&&!matchMedia('(prefers-reduced-motion: reduce)').matches){
   demo=(demo+1)%4
   const box=document.createElement('div')
   box.innerHTML=onboarding()
   $('.example').replaceWith(box.querySelector('.example'))
 }
},1550)


