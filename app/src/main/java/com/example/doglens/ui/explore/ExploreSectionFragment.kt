package com.example.doglens.ui.explore

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.doglens.MainActivity
import com.example.doglens.R
import com.example.doglens.data.repository.ExploreRepository
import com.example.doglens.ui.dog.SuggestedDogsFragment
import com.example.doglens.utils.bindPullRefresh
import com.example.doglens.utils.loadBreedPhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

internal class ExploreSectionFragment : Fragment(R.layout.fragment_explore_section) {
    private val repository by lazy { ExploreRepository() }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val section = ExploreSection.valueOf(requireArguments().getString(ARG_SECTION).orEmpty())
        view.findViewById<TextView>(R.id.exploreSectionTitle).text = section.title
        view.findViewById<TextView>(R.id.exploreSectionSubtitle).setText(when (section) {
            ExploreSection.CATEGORIES -> R.string.explore_categories_subtitle
            ExploreSection.TOPICS -> R.string.explore_topics_subtitle
            ExploreSection.USE_CASES -> R.string.explore_roles_subtitle
        })
        view.findViewById<View>(R.id.btnBack).setOnClickListener { parentFragmentManager.popBackStack() }
        val list = view.findViewById<RecyclerView>(R.id.exploreSectionList)
        val empty = view.findViewById<TextView>(R.id.tvEmpty)
        val progress = view.findViewById<View>(R.id.progressLoading)
        val adapter = GroupAdapter(section) { group ->
            (requireActivity() as MainActivity).openScreen(
                SuggestedDogsFragment.directory(group.title, section, group.id), R.color.explore_background
            )
        }
        list.layoutManager = if (section == ExploreSection.CATEGORIES) {
            val width = resources.configuration.run { screenWidthDp / fontScale }
            GridLayoutManager(requireContext(), if (width >= 720) 3 else if (width >= 300) 2 else 1)
        } else {
            LinearLayoutManager(requireContext())
        }
        list.adapter = adapter
        suspend fun load() {
            adapter.submit(repository.getGroups(section))
            empty.text = "Chưa có nội dung."
            empty.visibility = if (adapter.itemCount == 0) View.VISIBLE else View.GONE
        }
        bindPullRefresh(view.findViewById(R.id.exploreSectionRefresh)) { load() }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                withTimeout(8_000) { load() }
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                empty.text = "Không thể tải dữ liệu. Kéo xuống để thử lại."
                empty.visibility = View.VISIBLE
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                empty.text = "Không thể tải dữ liệu. Kéo xuống để thử lại."
                empty.visibility = View.VISIBLE
            } finally {
                progress.visibility = View.GONE
            }
        }
    }

    private class GroupAdapter(
        private val section: ExploreSection,
        private val onClick: (ExploreGroup) -> Unit
    ) : RecyclerView.Adapter<GroupAdapter.Holder>() {
        private var groups = emptyList<ExploreGroup>()

        fun submit(rows: List<ExploreGroup>) {
            groups = rows
            notifyDataSetChanged()
        }

        override fun getItemCount() = groups.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val layout = when (section) {
                ExploreSection.CATEGORIES -> R.layout.item_explore_category_tile
                ExploreSection.TOPICS -> R.layout.item_explore_topic_cover
                ExploreSection.USE_CASES -> R.layout.item_explore_directory
            }
            return Holder(LayoutInflater.from(parent.context).inflate(layout, parent, false))
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val group = groups[position]
            holder.itemView.findViewById<ImageView>(R.id.exploreGroupImage).loadBreedPhoto(group.imageUrl, group.imageRes)
            holder.itemView.findViewById<TextView>(R.id.exploreGroupTitle).text = group.title
            holder.itemView.findViewById<TextView>(R.id.exploreGroupDescription).text = group.description
            if (section != ExploreSection.TOPICS) {
                holder.itemView.backgroundTintList = ColorStateList.valueOf(palette[position % palette.size])
            }
            holder.itemView.setOnClickListener { onClick(group) }
        }

        class Holder(view: View) : RecyclerView.ViewHolder(view)

        private val palette = listOf("#EAF4FF", "#FFF5E6", "#F5EDFF", "#EAF8F5", "#FCEEF1").map(Color::parseColor)
    }

    companion object {
        private const val ARG_SECTION = "section"
        fun newInstance(section: ExploreSection) = ExploreSectionFragment().apply {
            arguments = bundleOf(ARG_SECTION to section.name)
        }
    }
}
