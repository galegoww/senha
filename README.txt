Cofre Android

Para gerar a versão de produção, execute Gerar APK no GitHub Actions.
O artefato Cofre-release-unsigned deve ser alinhado e assinado com a chave
de produção do Cofre em um ambiente autorizado. Use a mesma chave para todas
as versões de produção. Não envie a chave privada nem a senha ao repositório.

No menu do Cofre, Exportar backup criptografado cria um arquivo .cofre.
Guarde a chave de recuperação de cada cópia separada do arquivo.
Na tela de criação de um cofre, Restaurar backup abre o arquivo com a
chave de recuperação e pede uma nova frase-senha de pelo menos 15 caracteres.
A restauração não substitui um cofre existente.

Migração de APKs de depuração: a primeira versão de produção tem assinatura
diferente. Preserve a instalação original até verificar uma cópia
criptografada restaurável. A restauração aceita o arquivo vault.bin das
versões anteriores mediante a senha mestra original.
