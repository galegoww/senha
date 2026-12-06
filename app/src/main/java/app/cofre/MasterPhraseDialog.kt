package app.cofre

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal object MasterPhrase {
    private val words = """
        abelha abeto abrigo acervo acude adubo afeto agulha alface alforge algodao alicate
        aljava almoco altar amora ancora anel anjo apito arado arara areia argila
        arma armazem aroma arpao arroio asilo astro atalho aurora aveia azulejo bacia
        bala balde bambu banana barco barro batata beco beira bezerro bicho bilhete
        biscoito bloco boca boia boina bola bolha bolo bonde bone borda bota
        botao brasa brejo brisa broa broche cabra cacto caixa caju calda camelo
        camisa caneca canela canoa capa capim caracol carimbo carne carta casa casco
        casulo catavento cavalo cebola cedro cela celula cerca cesta chale chave chinelo
        chuva cifra circo cisne clarim clube cobra coco cofre colar colcha colmeia
        cometa concha coral corda coruja couro cravo creme cuba cuia cume cupula
        dado dama dardo degrau dente dia disco duna eco edificio elmo elenco
        enxada equipe erva escada escama escova escudo escola espada espuma esquilo estrela
        estufa faca faixa farol fecho feira feixe feltro feno ferro festa ficha
        figo fila filtro fita flauta flecha flor foca fogao folha fonte forno
        fosforo frasco fruta fumaca fundo gaiola galho galo ganso garfo garoa gato
        gaveta gelo gema girafa globo goiaba golfinho grama grilo gruta guarda harpa
        hiena horta hotel iceberg iglu ilha ima inseto iodo iris isca jabuti
        jacare jaqueta jardim jarra jaspe javali jiboia joia jornal juiz lago lamina
        lampada lapis laranja lata laudo lebre leme lente letra leque libra limao
        lince linha lobo loja lontra lua luva madeira mala malha mamao mapa
        marfim margem marisco martelo mata mato medalha meia mel melado melao milho
        mimosa moeda mola molde monte morango motor muda mural museu nabo navio
        neve ninho noite noz nuvem oboe ocarina ocre ostra ourico ovelha palha
        palma panda panela papel pato pausa pave pedra peixe pelica pena pente
        perna peru petala piada piano pipa pista pizza placa planeta planta pluma
        poente pomar pomba ponte porco porta pote prata prato prova pulga pulso
        punho quadro queijo quilo quiosque rabo radar raia raiz ralo ramo raposa
        rato rede remo renda rio risco ritmo rocha roda rodo rolo rosa
        roupa rubi sabia sabre saco saia sala salao saldo salmao salsa salto
        samba sapato sapo sardinha seda selo serra sino sirene sofa sol solda
        solo sombra sopa sorte suco sulco tabua taco taipa tambor tango tampa
        tapete tarefa tatu teatro tecla tecido teia telha tigela tigre tijolo tinta
        toalha toca toco tomate topo touca touro trilha trinco trigo trompa tubarao
        tulipa tunel uivo urna urso urubu uva vaga vagao vala vale vapor
        vela veludo vento verso viagem vidro vila vinco violao viola visita vitral
        voo xale xarope zebra zebu zinco
    """.trim().split(Regex("\\s+"))

    fun generate(): String = List(7) { words[Crypto.randomInt(words.size)] }.joinToString(" ")
}

@Composable
internal fun MasterPhraseDialog(onDismiss: () -> Unit, onUse: (String) -> Unit) {
    var phrase by remember { mutableStateOf(MasterPhrase.generate()) }
    var recorded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Frase-senha aleatória") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Guarde as palavras na ordem em que aparecem.")
                Text(
                    phrase,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
                TextButton(onClick = {
                    phrase = MasterPhrase.generate()
                    recorded = false
                }) { Text("Gerar outra frase") }
                Row {
                    Checkbox(checked = recorded, onCheckedChange = { recorded = it })
                    Text("Guardei a frase-senha.", Modifier.padding(top = 12.dp))
                }
            }
        },
        confirmButton = {
            Button(onClick = { onUse(phrase) }, enabled = recorded) { Text("Usar esta frase") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
