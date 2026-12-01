package com.example.doglens.ui.dog

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bumptech.glide.Glide
import com.example.doglens.MainActivity
import com.example.doglens.R
import com.example.doglens.data.model.Dog
import com.example.doglens.utils.loadBreedPhoto

class BreedCatalogFragment : Fragment() {
    private val viewModel: SuggestedDogsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.initializeQuery(arguments?.getString(QUERY).orEmpty())
        viewModel.load(null, null, null)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) =
        ComposeView(requireContext()).apply {
            id = R.id.breedCatalogCompose
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val state by viewModel.state.collectAsStateWithLifecycle()
                MaterialTheme(colorScheme = catalogColors) {
                    BreedCatalog(
                        title = arguments?.getString(TITLE) ?: stringResource(R.string.breed_catalog_title),
                        state = state,
                        onBack = { parentFragmentManager.popBackStack() },
                        onSearch = viewModel::setQuery,
                        onFilter = viewModel::setFilter,
                        onRefresh = { viewModel.load(null, null, null, refresh = true) },
                        onBreed = { dog ->
                            (requireActivity() as MainActivity).openScreen(
                                DogDetailFragment.newInstance(dog.id), R.color.explore_background
                            )
                        }
                    )
                }
            }
        }

    companion object {
        private const val TITLE = "catalog_title"
        private const val QUERY = "catalog_query"

        internal fun newInstance(title: String? = null, query: String = "") = BreedCatalogFragment().apply {
            arguments = bundleOf(TITLE to title, QUERY to query)
        }
    }
}

private val catalogColors = lightColorScheme(
    primary = Color(0xFF0866C9),
    background = Color(0xFFF4F7FC),
    surface = Color.White,
    onSurface = Color(0xFF10245E),
    onSurfaceVariant = Color(0xFF4F6383)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BreedCatalog(
    title: String,
    state: SuggestedDogsUiState,
    onBack: () -> Unit,
    onSearch: (String) -> Unit,
    onFilter: (SuggestedFilter) -> Unit,
    onRefresh: () -> Unit,
    onBreed: (Dog) -> Unit
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding().imePadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 6.dp, top = 8.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.breed_catalog_back))
            }
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        OutlinedTextField(
            value = state.query,
            onValueChange = onSearch,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            label = { Text(stringResource(R.string.breed_catalog_search)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_step_search), contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            shape = RoundedCornerShape(16.dp)
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = state.selectedFilter == SuggestedFilter.ALL,
                onClick = { onFilter(SuggestedFilter.ALL) },
                label = { Text(stringResource(R.string.breed_catalog_all)) }
            )
            FilterChip(
                selected = state.selectedFilter == SuggestedFilter.POPULAR,
                onClick = { onFilter(SuggestedFilter.POPULAR) },
                label = { Text(stringResource(R.string.breed_catalog_popular)) }
            )
        }
        if (state.error != null) {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.breed_catalog_error))
                Button(onClick = onRefresh) { Text(stringResource(R.string.breed_catalog_retry)) }
            }
        }
        PullToRefreshBox(
            isRefreshing = state.isLoading && state.rows.isNotEmpty(),
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f)
        ) {
            val loadingDescription = stringResource(R.string.breed_catalog_loading)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when {
                    state.rows.isNotEmpty() -> items(state.rows, key = { it.dog.id }) { row ->
                        BreedCatalogCard(row.dog, onClick = { onBreed(row.dog) })
                    }
                    state.isLoading -> items(5) { index ->
                        val description = if (index == 0) Modifier.semantics { contentDescription = loadingDescription }
                            else Modifier
                        BreedCatalogPlaceholder(description)
                    }
                    state.error == null -> item {
                        Text(
                            stringResource(R.string.breed_catalog_empty),
                            Modifier.padding(vertical = 24.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BreedCatalogCard(dog: Dog, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AndroidView(
                factory = { context -> ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
                modifier = Modifier.size(76.dp).clip(RoundedCornerShape(12.dp)),
                onReset = { Glide.with(it).clear(it) },
                onRelease = { Glide.with(it.context.applicationContext).clear(it) },
                update = { it.loadBreedPhoto(dog) }
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(dog.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                dog.origin?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                if (dog.description.isNotBlank()) {
                    Text(
                        dog.description, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun BreedCatalogPlaceholder(modifier: Modifier) {
    val fill = Color(0xFFDFEAF6)
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(76.dp).background(fill, RoundedCornerShape(12.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth(0.58f).height(15.dp).background(fill, RoundedCornerShape(6.dp)))
                Box(Modifier.fillMaxWidth(0.82f).height(12.dp).background(fill, RoundedCornerShape(6.dp)))
            }
        }
    }
}
