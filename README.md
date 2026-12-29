# NEXUS PHANTOM

Aplicativo Android para visualização de máscara cyber 3D rastreada pelo rosto e processamento de voz local.

## Recursos
- Câmera frontal com CameraX e detecção facial local por ML Kit.
- Renderização de GLB 3D pelo Filament, com materiais PBR, rig, blend shapes e animações do modelo.
- Importação de phantom_mask.glb pelo seletor de arquivos; a seleção é memorizada pelo Android.
- Piscadas, sorriso, algumas expressões e rotação da cabeça estimados pelas classificações faciais disponíveis no ML Kit.
- Prévia mini/expandida e opção para ocultar a prévia.
- PhantomVoice em PCM mono a 48 kHz, com deslocamento de pitch/formantes, EQ, modulação, saturação, compressão e limitador.
- Perfis PHANTOM, CYBER e OVERLORD.
- Sem permissão de Internet no Manifest.

## Importar a máscara 3D
1. Baixe phantom_mask.glb para o aparelho.
2. Abra NEXUS PHANTOM e toque em IMPORTAR MÁSCARA 3D (.GLB).
3. Selecione phantom_mask.glb. O app guarda a autorização de leitura para próximas aberturas.

A demo HTML é independente e serve para visualizar o modelo no Chrome; não é necessária para o app Android.

## Rastreamento e limites
O modelo contém 7 blend shapes e animações Blink, Serious, Smile, Laugh, Surprise, Anger e Demo. O app usa ML Kit para estimar piscadas, sorriso e pose da cabeça. Não recebe todos os coeficientes de um rastreador facial avançado. Raiva, surpresa e abertura da mandíbula são aproximações baseadas nos sinais disponíveis.

## Voz e privacidade
O processamento é reproduzido localmente pelo aplicativo. Não cria microfone virtual e não altera o áudio de WhatsApp, Instagram, Discord ou outros aplicativos. Use fones para evitar microfonia. Câmera e microfone são processados localmente.

## Build
GitHub Actions compila o APK de debug em cada push para main. O identificador do APK debug é com.nexus.phantom.debug. Compatibilidade declarada: Android 6.0 ou superior; teste físico ainda é necessário.
