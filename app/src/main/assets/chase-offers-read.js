(function(request) {
  'use strict';
  const own=(o,k)=>{if(!o||typeof o!=='object')return undefined;const d=Object.getOwnPropertyDescriptor(o,k);return d&&'value'in d?d.value:undefined;};
  const scalar=x=>typeof x==='string'&&x.length>0&&x.length<=256&&/^[\x20-\x7e]+$/.test(x)?x:
    typeof x==='number'&&Number.isSafeInteger(x)&&x>=0?String(x):null;
  const text=(x,max)=>typeof x==='string'&&x.length<=max?x:null;
  if(!request||request.version!==1||!/^[0-9a-f]{32}$/.test(request.nonce)||!['manifest','rows','accounts'].includes(request.mode))return null;
  const diagnostics=request.mode==='rows'&&own(request,'diagnostics')===true;
  const allowed=request.mode==='rows'?(diagnostics?'diagnostics,ids,mode,nonce,version':'ids,mode,nonce,version'):'mode,nonce,version';
  if(Object.keys(request).sort().join(',')!==allowed)return null;
  if(request.mode==='rows'&&(!Array.isArray(request.ids)||request.ids.length>250||request.ids.some(x=>scalar(x)!==x)||new Set(request.ids).size!==request.ids.length))return null;
  function accountData(routeAccount) {
    const sets=new Map();
    const anchors=Array.from(document.querySelectorAll('[data-testid="account-selector-trigger"], [data-testid="account-selector-readonly"], .userAccountSelectionDropdownContainer, .userSingleAccountContentContainer'));
    if(anchors.length>4)return {complete:false,accounts:[]};
    for(const anchor of anchors){
      if(anchor.closest&&anchor.closest('.offerTileGridSectionContainer, .carouselOfferTileContainer'))continue;
      const names=Object.getOwnPropertyNames(anchor).filter(x=>/^__reactFiber\$/.test(x));
      let fiber=names.length===1?own(anchor,names[0]):null;
      for(let depth=0;fiber&&depth<64;depth++,fiber=own(fiber,'return')){
        let dependency=own(own(fiber,'dependencies'),'firstContext');
        for(let n=0;dependency&&n<8;n++,dependency=own(dependency,'next')){
          const values=own(own(dependency,'memoizedValue'),'digitalProfileAccounts');
          if(!Array.isArray(values)||values.length===0||values.length>500)continue;
          const found=[];
          for(let i=0;i<values.length;i++){
            const value=own(values,String(i)),id=scalar(own(value,'digitalAccountIdentifier'));
            const ending=own(value,'maskedAccountNumber'),name=own(value,'accountNickname');
            if(id)found.push({id,name:text(name,160),ending:typeof ending==='string'&&/^[0-9]{4,5}$/.test(ending)?ending:null});
          }
          const ids=found.map(x=>x.id);
          if(found.length===values.length&&new Set(ids).size===found.length&&(!routeAccount||ids.includes(routeAccount)))sets.set([...ids].sort().join('\u0000'),found);
        }
      }
    }
    return {complete:sets.size===1,accounts:sets.size===1?[...sets.values()][0]:[]};
  }
  const before=location.href,url=new URL(before),accounts=new Set();
  if(url.origin!=='https://secure.chase.com'||url.pathname!=='/web/auth/dashboard'||url.username||url.password)return null;
  for(const section of [url.search.slice(1),url.hash.slice(1)])for(const match of section.matchAll(/(?:^|[?;&])accountid=([^&;]*)/gi)){
    try{const value=scalar(decodeURIComponent(match[1].replace(/\+/g,' ')));if(value)accounts.add(value);}catch(_){return null;}
  }
  if(request.mode==='accounts'){
    if(accounts.size>1)return null;
    const result=accountData(accounts.size===1?[...accounts][0]:null);
    return location.href===before?JSON.stringify({version:1,nonce:request.nonce,...result}):null;
  }
  if(accounts.size!==1)return null;
  const wanted=new Set(request.mode==='rows'?request.ids:[]);
  const account=[...accounts][0],grids=Array.from(document.querySelectorAll('.offerTileGridSectionContainer'));
  if(grids.length!==1)return null;
  const grid=Array.from(grids[0].querySelectorAll('[data-testid="commerce-tile"]'));
  const carousels=Array.from(document.querySelectorAll('.carouselOfferTileContainer'));
  if(grid.length>5000||carousels.length>32)return null;
  let limited=false,limitFlags=0,complete=true,mismatch=false;const offers=new Map(),positions=new Set(),totals=new Set();
  // Share the existing metadata-node ceiling across ancestor visits and relevant projections.
  // Cache complete parent chains, not a fixed depth that truncates ordinary issuer wrappers.
  const metadataBudget=10000,fiberCache=new WeakMap();let fiberVisits=0,fiberOutputs=0;
  const fiberLimit=flag=>{limited=true;limitFlags|=flag;};
  function fibers(node,flag){
    const names=Object.getOwnPropertyNames(node).filter(x=>/^__reactFiber\$/.test(x));
    if(names.length!==1)return [];
    let fiber=own(node,names[0]),chain=null,incomplete=false;const trail=[],active=new WeakSet();
    while(fiber&&typeof fiber==='object'){
      if(active.has(fiber)){incomplete=true;break;}
      const cached=fiberCache.get(fiber);
      if(cached){chain=cached.chain;incomplete=cached.incomplete;break;}
      if(fiberVisits>=metadataBudget){incomplete=true;break;}
      fiberVisits++;active.add(fiber);trail.push({fiber,props:own(fiber,'memoizedProps')});fiber=own(fiber,'return');
    }
    for(let i=trail.length-1;i>=0;i--){
      const {fiber,props}=trail[i];
      if(props&&typeof props==='object'&&(Object.getOwnPropertyDescriptor(props,'moipMerchantOffer')||
          ['carouselCategoryTitleText','carouselCategoryName','sourceRequestComponentName'].every(key=>Object.getOwnPropertyDescriptor(props,key))))
        chain={props,next:chain};
      fiberCache.set(fiber,{chain,incomplete});
    }
    if(incomplete)fiberLimit(flag);
    const props=[];
    for(let link=chain;link;link=link.next){
      if(fiberOutputs>=metadataBudget){fiberLimit(flag);break;}
      fiberOutputs++;props.push(link.props);
    }
    return props;
  }
  function source(props){
    const offer=own(props,'moipMerchantOffer'),id=scalar(own(offer,'offerIdentifier'));
    if(!id)return null;
    if(scalar(own(props,'accountId'))!==account){mismatch=true;return null;}
    return {id,offer};
  }
  function boundedField(object,key,max){
    if(object==null)return {value:null,complete:true};
    if(typeof object!=='object')return {value:null,complete:false};
    const descriptor=Object.getOwnPropertyDescriptor(object,key);
    if(!descriptor)return {value:null,complete:!(key in object)};
    if(!('value' in descriptor))return {value:null,complete:false};
    const value=descriptor.value;
    return value==null?{value:null,complete:true}:{value:text(value,max),complete:typeof value==='string'&&value.length<=max};
  }
  function detailFields(offer){
    const display=own(offer,'offerDisplayDetails'),dates=own(offer,'offerDetails');
    return [boundedField(display,'rewardDescriptionText',8192),boundedField(display,'marketingCopyText',8192),
      boundedField(display,'termsAndConditionsText',16384),boundedField(dates,'offerEndDate',64),boundedField(dates,'offerEndTimestamp',64)];
  }
  function actionFields(offer){
    const state=own(offer,'offerStatusName');
    return [typeof state==='string'?state:'UNKNOWN',...detailFields(offer).flatMap(field=>[field.value,field.complete])];
  }
  function insert(value,controls,ambiguous=false){
    if(!value)return;
    const previous=offers.get(value.id),fields=actionFields(value.offer),prior=previous&&actionFields(previous.offer);
    const conflict=ambiguous||previous?.conflict===true||!!prior&&fields.some((field,index)=>field!==prior[index]);
    if(conflict)complete=false;
    // The clicked grid owns its metadata. A conflicting carousel cannot certify its terms/state.
    const canonical=previous?.controls&&!controls?previous:value;
    offers.set(value.id,{...canonical,controls:controls||previous?.controls||null,conflict});
  }
  function tileControls(tile){
    const add=tile.querySelectorAll('[data-testid="commerce-tile-button"]').length;
    const check=tile.querySelectorAll('[data-testid="commerce-tile-icon"]').length;
    return {add:add===1,check:check===1,marked:add+check>0};
  }
  for(const tile of grid){
    const root=scalar(tile.getAttribute('id')),match=/^(\d{1,6}) of (\d{1,6})(?:\s|$)/.exec(tile.getAttribute('aria-label')||'');
    if(!match||+match[1]<1||+match[1]>+match[2]||+match[2]>5000||positions.has(+match[1]))complete=false;
    else{positions.add(+match[1]);totals.add(+match[2]);}
    const candidates=fibers(tile,1).map(source).filter(x=>x&&x.id===root);
    if(!root||candidates.length===0){complete=false;continue;}
    if(offers.has(root))complete=false;
    const value=candidates[0],fields=actionFields(value.offer);
    const ambiguous=candidates.some(x=>actionFields(x.offer).some((field,index)=>field!==fields[index]));
    insert(value,tileControls(tile),ambiguous);
  }
  function children(props){
    const found=[],seen=new WeakSet();let nodes=0,hitLimit=false;
    function visit(value,depth,kind){
      if(!value||typeof value!=='object'||seen.has(value))return;
      if(++nodes>metadataBudget){hitLimit=true;limitFlags|=8;return;}
      if(depth>12){hitLimit=true;limitFlags|=4;return;}seen.add(value);
      if(Array.isArray(value)){
        if(value.length>512){hitLimit=true;limitFlags|=16;return;}
        for(let i=0;i<value.length;i++)visit(own(value,String(i)),depth+1,'element');
      }else if(kind==='element')visit(own(value,'props'),depth+1,'props');
      else{const item=source(value);if(item)found.push(item);visit(own(value,'children'),depth+1,'element');}
    }
    visit(props,0,'props');return {found,hitLimit};
  }
  const featuredControls=new Map();
  for(const carousel of carousels){
    const visible=Array.from(carousel.querySelectorAll('[data-testid="commerce-tile"]')),reported=new Set();let labelsValid=visible.length>0;
    for(const tile of visible){const match=/^(\d{1,6}) of (\d{1,6})(?:\s|$)/.exec(tile.getAttribute('aria-label')||'');
      if(!match||+match[1]<1||+match[1]>+match[2]||+match[2]>5000)labelsValid=false;else reported.add(+match[2]);}
    const total=reported.size===1?[...reported][0]:null,candidates=new Map();
    for(const props of fibers(carousel,2)){
      if(!props||!Object.getOwnPropertyDescriptor(props,'carouselCategoryTitleText')||
         !Object.getOwnPropertyDescriptor(props,'carouselCategoryName')||!Object.getOwnPropertyDescriptor(props,'sourceRequestComponentName'))continue;
      const result=children(props);if(result.hitLimit){limited=true;continue;}
      const ids=new Set(result.found.map(x=>x.id));
      const matches=visible.every(tile=>{const id=scalar(tile.getAttribute('id'));return id&&(ids.has(id)||ids.has(id.replace(/^carousel_[0-9]{1,8}_/,'')));});
      if(labelsValid&&total&&ids.size===total&&result.found.length===total&&matches)candidates.set([...ids].sort().join('\u0000'),result.found);
    }
    if(candidates.size!==1){complete=false;continue;}
    const items=[...candidates.values()][0];
    for(const item of items)insert(item,null);
    if(wanted.size===0)continue;
    const ids=new Set(items.map(item=>item.id));
    for(const tile of visible){
      if(tile.closest('.offerTileGridSectionContainer'))continue;
      const raw=scalar(tile.getAttribute('id'));
      if(!raw)continue;
      const plain=raw.replace(/^carousel_[0-9]{1,8}_/,''),matches=[...new Set([raw,plain])].filter(id=>ids.has(id));
      if(matches.length!==1||!wanted.has(matches[0]))continue;
      const id=matches[0],controls=featuredControls.get(id)||[];
      controls.push(tileControls(tile));featuredControls.set(id,controls);
    }
  }
  if(mismatch||location.href!==before||offers.size>5000)return null;
  const total=totals.size===1?[...totals][0]:null;
  complete=complete&&!limited&&grid.length>0&&positions.size===grid.length&&total===grid.length&&
    document.querySelectorAll('.carouselExploreMoreGridContainer').length===1&&
    document.querySelectorAll('.carouselExploreMoreVirtualGridContainer').length===0;
  const sourceAccountData=accountData(account),sourceAccounts=sourceAccountData.accounts.map(x=>x.id);
  const ids=[...offers.keys()],rows=[];
  // Counts only, for the debug log: status names and which detail checks failed (owner report 2026-12-18: every offer UNKNOWN).
  const facts={},bump=k=>{facts[k]=(facts[k]||0)+1;};
  if(request.mode==='rows')for(const id of ids){
    if(!wanted.has(id))continue;
    const item=offers.get(id),display=own(item.offer,'offerDisplayDetails'),merchant=own(item.offer,'merchantDetails');
    const replicas=featuredControls.get(id);
    const controls=item.controls?.marked ? item.controls : replicas?.length===1 ? replicas[0] : null;
    const state=own(item.offer,'offerStatusName'),categories=own(item.offer,'offerCategories');
    const fields=detailFields(item.offer),[reward,marketing,terms,endDate,endTimestamp]=fields;
    if(diagnostics){bump('status:'+(typeof state==='string'&&/^[A-Z_]{1,40}$/.test(state)?state:'OTHER'));if(item.conflict)bump('conflict');
      ['reward','marketing','terms','endDate','endTimestamp'].forEach((n,i)=>{if(!fields[i].complete)bump('incomplete:'+n);});
      // Field names only, never values: which display and offer fields hold text, to find where terms live (owner
      // report 2026-12-19: two of three offers had no terms). Capped at 50 so the status and incomplete names stay under the envelope's 64-name limit.
      const named=(prefix,object,keep)=>{if(!object||typeof object!=='object')return;
        for(const key of Object.keys(object).slice(0,80)){if(!keep(own(object,key)))continue;
          const name=prefix+':'+(/^[A-Za-z_]{1,40}$/.test(key)?key:'OTHER');if(name in facts||Object.keys(facts).length<50)bump(name);}};
      named('display',display,value=>typeof value==='string'&&value.trim()!=='');
      named('offer',item.offer,value=>value!=null&&(typeof value==='object'||typeof value==='string'&&value.trim()!==''));}
    // Chase shows reward, marketing copy and terms in one details panel. When it has no dedicated terms field, the
    // marketing copy carries the offer's terms, so it is stored as terms (owner report 2026-12-18).
    const ownTerms=!!(terms.value&&terms.value.trim()),marketingTerms=!ownTerms&&!!(marketing.value&&marketing.value.trim());
    const description=[...new Set([reward.value,marketingTerms?null:marketing.value].filter(value=>value&&value.trim()))].join('\n\n');
    const detailsComplete=fields.every(field=>field.complete)&&description.length<=8192;
    const category=Array.isArray(categories)&&categories.length===1?text(own(own(categories,'0'),'offerCategoryName'),128):null;
    rows.push({id,category,merchant:text(own(merchant,'merchantName'),256),title:text(own(display,'offerHeaderText'),1024),
      description:text(description,8192)||null,terms:marketingTerms?marketing.value:terms.value,
      endDate:endDate.complete?endDate.value:'',endTimestamp:endTimestamp.value,
      state:!item.conflict&&(detailsComplete||state==='ACTIVATED')&&['ACTIVATED','NEW','SERVED'].includes(state)?state:'UNKNOWN',
      add:!item.conflict&&controls?.add===true,check:!item.conflict&&controls?.check===true});
  }
  const packet={version:1,nonce:request.nonce,complete,limited,accountsComplete:sourceAccountData.complete,accounts:sourceAccounts,ids,rows};
  if(diagnostics){packet.limitFlags=limitFlags;packet.facts=facts;}
  const result=JSON.stringify(packet);
  return result.length<=2097152?result:null;
})(__MILESTONE_OFFERS_REQUEST__);
