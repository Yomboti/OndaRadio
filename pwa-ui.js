(function(root){
  "use strict";
  function init(options){
    options=options||{};
    const doc=root.document;
    const load=typeof options.load==="function"?options.load:function(){};
    const toast=typeof options.toast==="function"?options.toast:function(){};
    const getActiveSection=typeof options.getActiveSection==="function"?options.getActiveSection:function(){return "explore";};
    const networkStatusEl=doc.getElementById("networkStatus");
    const retryButton=doc.getElementById("retryBtn");
    const pwaInstallBtn=doc.getElementById("pwaInstallBtn");
    const pwaInstallInfo=doc.getElementById("pwaInstallInfo");
    let deferredInstallPrompt=null;

    function updateNetworkStatus(){
      const online=root.navigator.onLine!==false;
      if(networkStatusEl){
        networkStatusEl.textContent=online?"● En línea":"● Sin conexión";
        networkStatusEl.classList.toggle("offline",!online);
        networkStatusEl.setAttribute("aria-label",online?"Con conexión":"Sin conexión");
      }
    }
    function updatePwaInstallState(){
      const standalone=(root.matchMedia&&root.matchMedia("(display-mode: standalone)").matches)||root.navigator.standalone===true;
      if(standalone){
        if(pwaInstallInfo)pwaInstallInfo.textContent="OndaRadio ya está instalada. La interfaz y tus listas locales pueden abrirse sin conexión; la radio necesita Internet.";
        if(pwaInstallBtn)pwaInstallBtn.hidden=true;
      }else if(!deferredInstallPrompt&&pwaInstallInfo){
        pwaInstallInfo.textContent="En Chrome Android, abre el menú ⋮ y elige «Instalar aplicación» o «Añadir a pantalla de inicio». Favoritos e historial quedan guardados en este dispositivo.";
      }
    }

    if(retryButton)retryButton.onclick=()=>load();
    root.addEventListener("offline",()=>{
      updateNetworkStatus();
      if(getActiveSection()==="explore")load();
    });
    root.addEventListener("online",()=>{
      updateNetworkStatus();
      if(getActiveSection()==="explore"&&retryButton){
        retryButton.hidden=false;
        const count=doc.getElementById("count");
        if(count)count.textContent="Conexión recuperada — toca Reintentar";
      }
    });
    updateNetworkStatus();

    root.addEventListener("beforeinstallprompt",event=>{
      event.preventDefault();
      deferredInstallPrompt=event;
      if(pwaInstallBtn)pwaInstallBtn.hidden=false;
      if(pwaInstallInfo)pwaInstallInfo.textContent="OndaRadio está lista para instalarse como aplicación en este dispositivo.";
    });
    if(pwaInstallBtn)pwaInstallBtn.onclick=async()=>{
      if(!deferredInstallPrompt){
        toast("Abre el menú ⋮ de Chrome y elige «Instalar aplicación».");
        return;
      }
      const promptEvent=deferredInstallPrompt;
      deferredInstallPrompt=null;
      pwaInstallBtn.disabled=true;
      try{
        await promptEvent.prompt();
        const choice=await promptEvent.userChoice;
        if(pwaInstallInfo)pwaInstallInfo.textContent=choice&&choice.outcome==="accepted"?"Instalación aceptada.":"Puedes instalarla más tarde desde el menú de Chrome.";
      }catch(error){
        if(pwaInstallInfo)pwaInstallInfo.textContent="No se pudo abrir el diálogo. Usa el menú ⋮ de Chrome para instalar.";
      }finally{
        pwaInstallBtn.disabled=false;
        pwaInstallBtn.hidden=true;
      }
    };
    root.addEventListener("appinstalled",()=>{
      deferredInstallPrompt=null;
      if(pwaInstallInfo)pwaInstallInfo.textContent="OndaRadio ya está instalada. Tus listas quedan en este dispositivo; la radio necesita Internet.";
      if(pwaInstallBtn)pwaInstallBtn.hidden=true;
      toast("OndaRadio quedó instalada.");
    });
    updatePwaInstallState();
    return {updateNetworkStatus,updatePwaInstallState};
  }
  root.OndaPwaUi={init};
})(window);
